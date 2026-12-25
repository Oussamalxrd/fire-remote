# FireKeys

Changes what the app buttons of a Fire TV remote do. Netflix, Prime Video, YouTube, Disney+ and the TV button can open any app or link, switch back to the last app, or put the Stick to sleep.

FireKeys is a small app that runs on the Fire TV itself. You set the buttons from [Fire Remote](../README.md) (phone: **More › Remote buttons**, laptop: **More › Remote buttons**) or over ADB.

- **No root.** It needs three permissions that you give once over ADB.
- **No internet.** The app doesn't have the internet permission, so it can't send anything anywhere.
- **Tested on** a Fire TV Stick 4K with Fire OS 8.1.8. It recognizes buttons by what Fire OS writes in its log, so other models or versions may need changes.
- **Amazon may block it.** It has blocked other button remappers before, so FireKeys could stop working one day. It also doesn't run on the newer Vega OS sticks, which can't run Android apps.

## Install

You need ADB debugging on the TV ([how to turn it on](../README.md#first-on-the-tv)) and `adb` on a computer. It comes with [scrcpy](https://github.com/Genymobile/scrcpy/releases).

1. Download `FireKeys-<version>.apk` from [Releases](https://github.com/Oussamalxrd/fire-remote/releases).
2. Connect and install, with your TV's address:

   ```sh
   adb connect 192.168.137.50:5555
   adb install -r FireKeys-0.4.apk
   ```

3. Give the permissions, **then** start it:

   ```sh
   adb shell pm grant com.oussama.firekeys android.permission.READ_LOGS
   adb shell appops set com.oussama.firekeys SYSTEM_ALERT_WINDOW allow
   adb shell dumpsys deviceidle whitelist +com.oussama.firekeys
   adb shell dpm set-active-admin com.oussama.firekeys/.AdminReceiver
   adb shell am start -n com.oussama.firekeys/.MainActivity
   ```

The TV shows a status page. Every line at the top should say **OK**. Press Home: FireKeys keeps running and starts again by itself after a reboot.

| Permission | Why |
|---|---|
| `READ_LOGS` | To notice the button press. Fire OS doesn't send app buttons to apps, it only logs them. |
| `SYSTEM_ALERT_WINDOW` | Android only lets an app open other apps from the background with this. FireKeys draws nothing on screen. |
| Battery whitelist | So Fire OS doesn't stop it. |
| Device admin | Only for **Sleep**: it can lock the screen and nothing else. Skip that line if you don't use Sleep. |

Updating: `adb install -r` with the new APK. Buttons and permissions are kept.

## Set the buttons

The easy way is **Remote buttons** in Fire Remote. Over ADB:

```sh
# a button opens an app
adb shell am broadcast -n com.oussama.firekeys/.ConfigReceiver -a com.oussama.firekeys.SET --es button YouTube --es target org.smarttube.stable
# back to normal
adb shell am broadcast -n com.oussama.firekeys/.ConfigReceiver -a com.oussama.firekeys.SET --es button YouTube
# everything back to normal
adb shell am broadcast -n com.oussama.firekeys/.ConfigReceiver -a com.oussama.firekeys.SET --ez clear_all true
# try a button without the remote
adb shell am broadcast -n com.oussama.firekeys/.ConfigReceiver -a com.oussama.firekeys.SET --es test YouTube
# read the buttons and the status (JSON after data=)
adb shell am broadcast -n com.oussama.firekeys/.ConfigReceiver -a com.oussama.firekeys.GET
```

| Button | |
|---|---|
| `Netflix`, `PrimeVideo`, `YouTube`, `Disney` | The app buttons. They can't be held: the remote sends press and release at once. |
| `TV` | The TV button. |
| `TV.long` | The TV button held for 0.7 s. If it isn't set, holding does the same as pressing. |

| Target | |
|---|---|
| `org.smarttube.stable` | An app, by package name. |
| `com.example.app/.SomeActivity` | One screen of an app. |
| `https://…` | A link, in the app that handles it. |
| `firekeys:lastapp` | Switches back to the app you used before. Home screens don't count. |
| `firekeys:sleep` | Puts the Stick in standby. Needs the device admin line above. |

**Another app button on your remote?** Press it, then run `GET`. If `lastButton` shows a name such as `asin:B0…` or `pkg:com.…`, use that name as the button.

## Troubleshooting

| Problem | What to do |
|---|---|
| **`lastButton` stays `-`** | `READ_LOGS` only counts from the next start. Run `adb shell am force-stop com.oussama.firekeys`, then the `am start` line from step 3. |
| **The Appstore flashes before the app opens** | Normal. Fire OS opens its own page first, and FireKeys puts your app on top of it. |
| **`target not installed`** | The package name is wrong, or the app isn't on this TV. |
| **Last app opens my home screen** | Happens once with a home screen app that replaces Amazon's. Open an app and press Home, then do it once more: FireKeys then knows it's a home screen. |
| **Sleep does nothing** | Run the `dpm set-active-admin` line. |

## Uninstall

Android won't remove a device admin, so turn that off first:

```sh
adb shell am broadcast -n com.oussama.firekeys/.ConfigReceiver -a com.oussama.firekeys.SET --ez admin_off true
adb uninstall com.oussama.firekeys
```

The buttons go back to normal.

## How it works

FireKeys follows `logcat`. A press shows up as an activity start by the system (uid 1000), plus a `FireTv App Keys "<name>"` line in Amazon's `vitals` buffer. Opening the same app from the home screen produces neither, so tiles are never redirected.

After a press it opens your target. For 2.5 seconds it puts the target back on top if the Appstore page or the button's own app comes up, at most 3 times. Pressing Home cancels that.

Key events in the log tell it how long the TV button was held, and `ActivityChanged` lines tell it which app was used before, for `firekeys:lastapp`.

Only the ADB shell can send `SET` and `GET`: the receiver requires the `DUMP` permission, which normal apps can't get.

## Build

```sh
ANDROID_HOME=/path/to/sdk ./build.sh
```

You need JDK 17+, Android build-tools 34.0.0 and platform `android-30`. No Gradle. Signing is explained at the top of [`build.sh`](build.sh).

An APK signed with your own key won't install over the one from Releases: uninstall that first. Release certificate SHA-256:
`49:12:07:E5:AF:AD:D6:FF:1B:13:F6:6D:4A:08:C7:FE:60:EF:37:D0:13:6D:37:CF:89:6C:59:12:4E:93:10:22`

[MIT license](../LICENSE), © 2026 Oussama Lamaizi.
