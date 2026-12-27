// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package com.oussama.firekeys;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.Map;
import java.util.TreeMap;

/** Button -> target mapping and status, kept in SharedPreferences on the Fire TV. */
final class Store {
    private static final String MAP = "map";
    private static final String STATE = "state";

    private Store() {}

    private static SharedPreferences map(Context c) {
        return c.getSharedPreferences(MAP, Context.MODE_PRIVATE);
    }

    private static SharedPreferences state(Context c) {
        return c.getSharedPreferences(STATE, Context.MODE_PRIVATE);
    }

    static String target(Context c, String button) {
        String t = map(c).getString(button, null);
        return (t == null || t.trim().isEmpty()) ? null : t.trim();
    }

    static void set(Context c, String button, String target) {
        if (target == null || target.trim().isEmpty()) {
            map(c).edit().remove(button).apply();
        } else {
            map(c).edit().putString(button, target.trim()).apply();
        }
    }

    static void clearAll(Context c) {
        map(c).edit().clear().apply();
    }

    static Map<String, String> all(Context c) {
        TreeMap<String, String> out = new TreeMap<>();
        for (Map.Entry<String, ?> e : map(c).getAll().entrySet()) {
            out.put(e.getKey(), String.valueOf(e.getValue()));
        }
        return out;
    }

    static void putStatus(Context c, String key, String value) {
        state(c).edit().putString(key, value).apply();
    }

    static String status(Context c, String key) {
        return state(c).getString(key, "-");
    }

    /** Replacement home screen found by HomeFinder, or null. */
    static String home(Context c) {
        return state(c).getString("home", null);
    }

    static JSONObject toJson(Context c) {
        JSONObject o = new JSONObject();
        try {
            JSONObject m = new JSONObject();
            for (Map.Entry<String, String> e : all(c).entrySet()) m.put(e.getKey(), e.getValue());
            o.put("map", m);
            o.put("readLogs", Checks.readLogs(c));
            o.put("overlay", Checks.overlay(c));
            o.put("admin", Checks.admin(c));
            o.put("recent", status(c, "recent"));
            o.put("home", status(c, "home"));
            o.put("service", status(c, "service"));
            o.put("source", status(c, "source"));
            o.put("lastButton", status(c, "lastButton"));
            o.put("lastAction", status(c, "lastAction"));
        } catch (Exception ignored) {
        }
        return o;
    }
}
