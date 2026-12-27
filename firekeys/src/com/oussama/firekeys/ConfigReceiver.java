// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package com.oussama.firekeys;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

/**
 * Config over ADB (explicit component, sender must hold DUMP = adb shell):
 *
 *   SET one button:  am broadcast -n com.oussama.firekeys/.ConfigReceiver -a com.oussama.firekeys.SET
 *                      --es button YouTube --es target com.netflix.ninja
 *   Unmap a button:  same, without --es target
 *   Clear all:       ... -a com.oussama.firekeys.SET --ez clear_all true
 *   Try a button:    ... -a com.oussama.firekeys.SET --es test TV.long     (acts as if it had been pressed)
 *   Drop the admin:  ... -a com.oussama.firekeys.SET --ez admin_off true   (needed before uninstalling)
 *   Read state:      ... -a com.oussama.firekeys.GET      (JSON in the "data=" part of the output)
 */
public class ConfigReceiver extends BroadcastReceiver {
    static final String SET = "com.oussama.firekeys.SET";

    @Override
    public void onReceive(Context c, Intent i) {
        if (SET.equals(i.getAction())) {
            if (i.getBooleanExtra("clear_all", false)) Store.clearAll(c);
            String button = i.getStringExtra("button");
            if (button != null && !button.trim().isEmpty()) {
                Store.set(c, button.trim(), i.getStringExtra("target"));
            }
            if (i.getBooleanExtra("admin_off", false) && Checks.admin(c)) {
                DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
                dpm.removeActiveAdmin(new ComponentName(c, AdminReceiver.class));
            }
            KeyWatchService.start(c, i.getStringExtra("test"));
        }
        setResultCode(Activity.RESULT_OK);
        setResultData(Store.toJson(c).toString());
    }
}
