// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package com.oussama.firekeys;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Follows logcat, detects Fire TV remote app-button presses and opens the mapped app instead.
 *
 * Timing (from the captured logs): the button's own app, or the Appstore page for a
 * not-installed app, comes up 0-700 ms after the press. For GUARD_MS after a press, any
 * foreign activity start is answered by bringing the target back on top (max MAX_RELAUNCH).
 *
 * Besides apps and links, a button can hold two actions: LAST_APP (switch back to the app used
 * before) and SLEEP (standby). "<button>.long" is what a button held for LONG_MS does.
 */
public class KeyWatchService extends Service {
    private static final String TAG = "FireKeys";
    private static final String CHANNEL = "firekeys";
    private static final long DEBOUNCE_MS = 1500;
    private static final long GUARD_MS = 2500;
    private static final int MAX_RELAUNCH = 3;
    private static final long BACKLOG_SKIP_MS = 400;
    private static final long LONG_MS = 700;
    private static final long PRESS_STALE_MS = 2000;
    private static final long SLEEP_DELAY_MS = 700;
    private static final int MAX_RECENT = 8;

    static final String LAST_APP = "firekeys:lastapp";
    static final String SLEEP = "firekeys:sleep";

    /** Preferred: system + Amazon's vitals buffer + events. Fallbacks if a buffer can't be opened. */
    private static final String[][] COMMANDS = {
            {"logcat", "-v", "brief", "-T", "1", "-b", "system", "-b", "vitals", "-b", "events",
                    "ActivityTaskManager:I", "Vlog:I", "remote_perf:I", "*:S"},
            {"logcat", "-v", "brief", "-T", "1", "-b", "system", "-b", "vitals",
                    "ActivityTaskManager:I", "Vlog:I", "*:S"},
            {"logcat", "-v", "brief", "-T", "1", "-b", "system",
                    "ActivityTaskManager:I", "*:S"},
    };
    private static final String[] SOURCE_NAMES = {"system+vitals+events", "system+vitals", "system only"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile java.lang.Process proc;

    // Detection state, guarded by "this" (logcat thread and test presses)
    private final HashMap<String, Long> lastHit = new HashMap<>();
    private Intent guardIntent;
    private String guardPkg;
    private int guardUid = -1;
    private long guardUntil;
    private int relaunches;
    private boolean guardHome;
    private String lastActionBase = "-";
    private long keyDown = -1;
    private long keyUp = -1;
    private String fg;
    private final ArrayDeque<String> recent = new ArrayDeque<>();
    private final HashMap<String, Boolean> appCache = new HashMap<>();
    private Set<String> launchers;
    private final HomeFinder homeFinder = new HomeFinder();
    private String home; // replacement home screen found by homeFinder, or null

    static void start(Context c) {
        start(c, null);
    }

    /** test = a button name to treat as pressed ("TV", "TV.long"), or null. */
    static void start(Context c, String test) {
        Intent i = new Intent(c, KeyWatchService.class);
        if (test != null) i.putExtra("test", test);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        for (String p : Store.status(this, "recent").split(",")) {
            if (!p.isEmpty() && !p.equals("-")) recent.addLast(p);
        }
        home = Store.home(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!running) {
            running = true;
            new Thread(this::loop, "firekeys-logcat").start();
        }
        String test = intent == null ? null : intent.getStringExtra("test");
        if (test != null && !test.trim().isEmpty()) {
            final String t = test.trim();
            new Thread(() -> {
                synchronized (this) {
                    boolean isLong = t.endsWith(".long");
                    String b = isLong ? t.substring(0, t.length() - 5) : t;
                    onButton(b, SystemClock.elapsedRealtime(), isLong);
                }
            }, "firekeys-test").start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        java.lang.Process p = proc;
        if (p != null) p.destroy();
        Store.putStatus(this, "service", "stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------------------------------------------------------- logcat loop

    private void loop() {
        int variant = 0;
        while (running) {
            long t0 = SystemClock.elapsedRealtime();
            String last = runLogcat(variant);
            if (!running) break;
            long alive = SystemClock.elapsedRealtime() - t0;
            if (alive < 3000 && variant < COMMANDS.length - 1) {
                Log.w(TAG, SOURCE_NAMES[variant] + " failed (" + last + "), falling back");
                variant++;
                continue;
            }
            Store.putStatus(this, "service", "logcat ended (" + last + "), restarting");
            SystemClock.sleep(2000);
        }
    }

    /** Runs one logcat process until it ends; returns its last output line. */
    private String runLogcat(int variant) {
        java.lang.Process p = null;
        String last = "eof";
        try {
            p = new ProcessBuilder(COMMANDS[variant]).redirectErrorStream(true).start();
            proc = p;
            Store.putStatus(this, "source", SOURCE_NAMES[variant]);
            Store.putStatus(this, "service", "running");
            long skipUntil = SystemClock.elapsedRealtime() + BACKLOG_SKIP_MS;
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while (running && (line = r.readLine()) != null) {
                last = line;
                if (SystemClock.elapsedRealtime() < skipUntil) continue;
                try {
                    handle(line);
                } catch (Exception e) {
                    Log.e(TAG, "handle failed", e);
                }
            }
        } catch (Exception e) {
            last = e.toString();
        } finally {
            if (p != null) p.destroy();
        }
        return last;
    }

    // ---------------------------------------------------------------- detection

    private synchronized void handle(String line) {
        long now = SystemClock.elapsedRealtime();
        long[] key = LineParser.keyQueue(line);
        if (key != null) {
            if (key[0] == 1) keyDown = key[1];
            else keyUp = key[1];
            return;
        }
        String front = LineParser.foreground(line);
        if (front != null) {
            onForeground(front);
            return;
        }
        if (LineParser.isStart(line)) {
            String found = homeFinder.onStart(line, now, android.os.Process.myUid());
            if (found != null && !found.equals(home)) onHomeFound(found);
        }
        String button = LineParser.button(line);
        if (button != null) {
            onButton(button, now, pressMs() >= LONG_MS);
        } else if (guardIntent != null && now < guardUntil && LineParser.isStart(line)) {
            guard(line);
        }
    }

    /** How long the last key was held (or has been held so far); 0 without a recent key event. */
    private long pressMs() {
        if (keyDown < 0) return 0;
        long now = SystemClock.uptimeMillis();
        long end = keyUp >= keyDown ? keyUp : now;
        if (now - end > PRESS_STALE_MS) return 0;
        long held = end - keyDown;
        return held < 0 ? 0 : held;
    }

    private void onButton(String button, long now, boolean isLong) {
        Long prev = lastHit.get(button);
        if (prev != null && now - prev < DEBOUNCE_MS) return; // same press seen in both buffers
        lastHit.put(button, now);

        guardIntent = null; // a new press always cancels the previous guard
        guardUntil = 0;

        String target = isLong ? Store.target(this, button + ".long") : null;
        if (target != null) button = button + ".long";
        else target = Store.target(this, button); // nothing set for holding: same as a press
        Store.putStatus(this, "lastButton",
                stamp() + "  " + button + (isLong ? " (" + pressMs() + " ms)" : ""));

        if (target == null) {
            setLastAction(button + ": not mapped");
            return;
        }
        if (SLEEP.equals(target)) {
            sleep(button, now);
            return;
        }
        String app = target;
        if (LAST_APP.equals(target)) {
            app = previousApp();
            if (app == null) {
                setLastAction(button + " -> last app: none yet");
                return;
            }
        }
        Intent i = buildIntent(app);
        if (i == null) {
            setLastAction(button + " -> " + app + ": target not installed");
            return;
        }
        startGuarded(i, now, false);
        setLastAction(button + " -> " + (app.equals(target) ? target : "last app " + app));
    }

    private void guard(String line) {
        int uid = LineParser.fromUid(line);
        if (uid == android.os.Process.myUid()) return;
        if (LineParser.isHome(line)) { // user pressed Home: stop fighting
            guardIntent = null;
            return;
        }
        String pkg = LineParser.startPackage(line);
        if (pkg == null || pkg.equals(getPackageName())) return;
        if (pkg.equals(guardPkg) || (guardHome && isLauncher(pkg))) return;
        if (uid >= 0 && uid == guardUid) return;
        if (relaunches >= MAX_RELAUNCH) return;
        relaunches++;
        launch(guardIntent, 120);
        Store.putStatus(this, "lastAction", lastActionBase + "  (back on top of " + pkg + " x" + relaunches + ")");
    }

    // ---------------------------------------------------------------- last app

    private void onForeground(String pkg) {
        fg = pkg;
        if (!isApp(pkg)) return;
        if (pkg.equals(recent.peekFirst())) return;
        recent.remove(pkg);
        recent.addFirst(pkg);
        while (recent.size() > MAX_RECENT) recent.removeLast();
        Store.putStatus(this, "recent", String.join(",", recent));
    }

    private void onHomeFound(String pkg) {
        home = pkg;
        Store.putStatus(this, "home", pkg);
        if (recent.remove(pkg)) Store.putStatus(this, "recent", String.join(",", recent));
    }

    /** The app used before the one in front (from the home screen: the last one used), or null. */
    private String previousApp() {
        for (String p : recent) {
            if (!p.equals(fg) && isApp(p)) return p;
        }
        return null;
    }

    /** An app the user opens: not FireKeys, a home screen, or the pages the buttons themselves bring up. */
    private boolean isApp(String pkg) {
        if (pkg.equals(getPackageName()) || isLauncher(pkg)) return false;
        if (pkg.equals("com.amazon.tv.livetv") || pkg.equals("com.amazon.venezia")) return false;
        Boolean known = appCache.get(pkg);
        if (known == null) {
            PackageManager pm = getPackageManager();
            known = pm.getLeanbackLaunchIntentForPackage(pkg) != null || pm.getLaunchIntentForPackage(pkg) != null;
            appCache.put(pkg, known);
        }
        return known;
    }

    private boolean isLauncher(String pkg) {
        if (launchers == null) {
            launchers = new HashSet<>();
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            for (ResolveInfo r : getPackageManager().queryIntentActivities(home, 0)) {
                launchers.add(r.activityInfo.packageName);
            }
        }
        return launchers.contains(pkg) || pkg.contains("launcher") || pkg.equals(home);
    }

    // ---------------------------------------------------------------- sleep

    /** Puts the app in front back on top of the page the button opened, then goes to standby. */
    private void sleep(String button, long now) {
        Intent back = fg != null && (isApp(fg) || fg.equals(home)) ? buildIntent(fg) : null;
        boolean home = false;
        if (back == null) {
            back = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            home = true;
        }
        startGuarded(back, now, home);
        main.postDelayed(() -> {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            if (!Checks.admin(this)) {
                setLastAction(button + " -> sleep: needs 'adb shell dpm set-active-admin "
                        + getPackageName() + "/.AdminReceiver'");
                return;
            }
            try {
                dpm.lockNow();
                setLastAction(button + " -> sleep");
            } catch (Exception e) {
                setLastAction(button + " -> sleep failed: " + e.getMessage());
            }
        }, SLEEP_DELAY_MS);
    }

    // ---------------------------------------------------------------- launching

    /** Opens i and keeps it on top for GUARD_MS. home = i is the home screen. */
    private void startGuarded(Intent i, long now, boolean home) {
        guardIntent = i;
        guardHome = home;
        guardPkg = home ? null : packageOf(i);
        guardUid = uidOf(guardPkg);
        guardUntil = now + GUARD_MS;
        relaunches = 0;
        launch(i, 0);
    }

    private void launch(final Intent i, long delayMs) {
        main.postDelayed(() -> {
            try {
                startActivity(i);
            } catch (Exception e) {
                setLastAction("launch failed: " + e.getMessage());
            }
        }, delayMs);
    }

    /** target = package name, "pkg/cls" component, or http(s) URL. */
    private Intent buildIntent(String t) {
        PackageManager pm = getPackageManager();
        Intent i;
        if (t.startsWith("http://") || t.startsWith("https://")) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse(t));
        } else if (t.contains("/")) {
            ComponentName cn = ComponentName.unflattenFromString(t);
            if (cn == null) return null;
            i = new Intent(Intent.ACTION_MAIN).setComponent(cn);
        } else {
            i = pm.getLeanbackLaunchIntentForPackage(t);
            if (i == null) i = pm.getLaunchIntentForPackage(t);
            if (i == null) return null;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return i.resolveActivity(pm) == null ? null : i;
    }

    private String packageOf(Intent i) {
        ComponentName cn = i.getComponent();
        if (cn == null) cn = i.resolveActivity(getPackageManager());
        return cn == null ? null : cn.getPackageName();
    }

    private int uidOf(String pkg) {
        if (pkg == null) return -1;
        try {
            return getPackageManager().getApplicationInfo(pkg, 0).uid;
        } catch (Exception e) {
            return -1;
        }
    }

    // ---------------------------------------------------------------- misc

    private void setLastAction(String s) {
        lastActionBase = stamp() + "  " + s;
        Store.putStatus(this, "lastAction", lastActionBase);
        Log.i(TAG, s);
    }

    private static String stamp() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }

    private Notification buildNotification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(
                    new NotificationChannel(CHANNEL, "FireKeys", NotificationManager.IMPORTANCE_MIN));
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        return b.setContentTitle("FireKeys")
                .setContentText("Remote buttons remapped")
                .setSmallIcon(R.drawable.icon)
                .setOngoing(true)
                .build();
    }
}
