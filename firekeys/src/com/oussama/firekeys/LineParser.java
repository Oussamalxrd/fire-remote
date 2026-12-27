// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package com.oussama.firekeys;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises Fire TV remote app-button presses in logcat lines (Fire OS 8 / Android 11).
 *
 * Two independent signatures, both observed on a Fire TV Stick 4K (Fire OS 8.1.8, November 2026):
 *  1. vitals buffer:  Vlog: AppKeyUsageStats:FireTv App Keys:... "YouTube"#"1.0"}}
 *  2. system buffer:  ActivityTaskManager: START u0 {...} from uid 1000
 *       - not-installed / Amazon apps go through the Appstore's AppLaunchActivity (amzns://apps/android?...)
 *       - installed Netflix is started directly with category LAUNCHER
 *       - the TV button opens the live TV guide (livetv://showGuideButtonContent)
 * Launches from a launcher tile come from the launcher's uid, never uid 1000, so they don't match.
 *
 * Two more lines are followed: key events in the system buffer (how long a button is held) and
 * remote_perf's ActivityChanged in the events buffer (which app is in front, for "last app").
 */
final class LineParser {
    private LineParser() {}

    private static final Pattern VITALS = Pattern.compile("FireTv App Keys.*\"([^\"#$]+)\"#\"1\\.0\"\\}\\}");
    private static final Pattern ASIN = Pattern.compile("[?&]asin=([A-Za-z0-9]+)");
    private static final Pattern PKG_PARAM = Pattern.compile("[?&]p=([A-Za-z0-9._]+)");
    private static final Pattern CMP = Pattern.compile("cmp=([A-Za-z0-9_.]+)/");
    private static final Pattern FROM_UID = Pattern.compile("from uid (\\d+)");
    /** [interceptKeyBeforeQueueing,device,1=down 0=up,key code,event time in uptime ms,...] */
    private static final Pattern KEY_Q =
            Pattern.compile("\\[interceptKeyBeforeQueueing,[^,]*,([01]),\\d+,(\\d+),");
    private static final Pattern FG = Pattern.compile("ActivityChanged:.*\"packageName\"#\"([A-Za-z0-9._]+)\"");

    /** Button name if this line is an app-button press, else null. */
    static String button(String line) {
        if (line.contains("FireTv App Keys")) {
            Matcher m = VITALS.matcher(line);
            return m.find() ? m.group(1) : null;
        }
        if (!isStart(line) || !line.contains("from uid 1000")) return null;

        if (line.contains("livetv://showGuideButtonContent")) return "TV";
        if (line.contains("com.amazon.venezia/.pdi.AppLaunchActivity") && line.contains("amzns://apps/android")) {
            if (line.contains("deeplink_prime_video")) return "PrimeVideo";
            Matcher a = ASIN.matcher(line);
            if (a.find()) {
                String asin = a.group(1);
                if (asin.equals("B07T771SPH")) return "YouTube";
                if (asin.equals("B07Y8SJGCV")) return "Disney";
                return "asin:" + asin;
            }
            Matcher p = PKG_PARAM.matcher(line);
            return p.find() ? "pkg:" + p.group(1) : null;
        }
        if (line.contains("pkg=com.netflix.ninja") && line.contains("cat=[android.intent.category.LAUNCHER]")) {
            return "Netflix";
        }
        return null;
    }

    /** {1 = down / 0 = up, event time} if this line is a key event, else null. */
    static long[] keyQueue(String line) {
        if (!line.contains("interceptKeyBeforeQueueing")) return null;
        Matcher m = KEY_Q.matcher(line);
        if (!m.find()) return null;
        try {
            return new long[] {Long.parseLong(m.group(1)), Long.parseLong(m.group(2))};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Package that just came to the front, or null. */
    static String foreground(String line) {
        if (!line.contains("ActivityChanged")) return null;
        Matcher m = FG.matcher(line);
        return m.find() ? m.group(1) : null;
    }

    static boolean isStart(String line) {
        return line.contains("START u0 {");
    }

    static boolean isHome(String line) {
        return line.contains("android.intent.category.HOME");
    }

    /** Package of the activity being started, or null. */
    static String startPackage(String line) {
        Matcher m = CMP.matcher(line);
        return m.find() ? m.group(1) : null;
    }

    /** uid that requested the start, or -1. */
    static int fromUid(String line) {
        Matcher m = FROM_UID.matcher(line);
        if (!m.find()) return -1;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
