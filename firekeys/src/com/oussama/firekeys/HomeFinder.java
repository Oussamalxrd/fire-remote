// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package com.oussama.firekeys;

/**
 * Finds a home screen that replaces Amazon's without being registered as one: such an app waits for
 * Home and then opens itself on top, so its start is the next one after the HOME start, well within
 * a second. Seen after two Home presses in a row, it is taken for the home screen.
 */
final class HomeFinder {
    static final long WINDOW_MS = 1500;
    private static final int FIRST_APP_UID = 10000;

    private long homeAt = -1;
    private String candidate;

    /** Feed every activity start. Returns the replacement home screen's package once found, else null. */
    String onStart(String line, long now, int myUid) {
        int uid = LineParser.fromUid(line);
        if (LineParser.isHome(line)) {
            if (uid == myUid) return null; // FireKeys going home itself, not a Home press
            if (homeAt >= 0) candidate = null; // nothing opened itself after the last Home press
            homeAt = now;
            return null;
        }
        if (homeAt < 0) return null;
        boolean soon = now - homeAt < WINDOW_MS;
        homeAt = -1; // only the first start after Home counts
        String pkg = LineParser.startPackage(line);
        if (!soon || uid < FIRST_APP_UID || uid == myUid || pkg == null) { // the user opened something
            candidate = null;
            return null;
        }
        if (pkg.equals(candidate)) return pkg;
        candidate = pkg;
        return null;
    }
}
