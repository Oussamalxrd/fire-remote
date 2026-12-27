// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package com.oussama.firekeys;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

import java.util.Map;

/** Status screen on the TV. Opening it also (re)starts the watcher. */
public class MainActivity extends Activity {
    private TextView tv;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        tv = new TextView(this);
        tv.setTextSize(20);
        tv.setPadding(80, 50, 80, 50);
        tv.setTextColor(0xFFEDEDED);
        tv.setBackgroundColor(0xFF12161C);
        setContentView(tv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        KeyWatchService.start(this);
        render();
        tv.postDelayed(this::render, 800);
    }

    private void render() {
        StringBuilder s = new StringBuilder("FireKeys\n\n");
        s.append(Checks.readLogs(this) ? "OK   " : "MISSING   ").append("Read system log (READ_LOGS)\n");
        s.append(Checks.overlay(this) ? "OK   " : "MISSING   ").append("Open apps from background (SYSTEM_ALERT_WINDOW)\n");
        s.append(Checks.admin(this) ? "OK   " : "MISSING   ").append("Sleep action (device admin)\n");
        s.append("Service: ").append(Store.status(this, "service"))
                .append("   |   Source: ").append(Store.status(this, "source")).append("\n\n");
        s.append("Buttons\n");
        Map<String, String> m = Store.all(this);
        if (m.isEmpty()) s.append("   (none mapped)\n");
        for (Map.Entry<String, String> e : m.entrySet()) {
            s.append("   ").append(e.getKey()).append("  ->  ").append(e.getValue()).append('\n');
        }
        s.append("\nLast press:   ").append(Store.status(this, "lastButton"));
        s.append("\nLast action:  ").append(Store.status(this, "lastAction"));
        tv.setText(s);
    }
}
