Fire Remote for Android - phase 1 (core remote)

INSTALL
  1. Open FireRemote-Phone.apk on the phone and allow installing from that app when asked.
     If Play Protect warns: More details > Install anyway.
  2. The phone must reach the Fire TV Stick: join the laptop hotspot, or use Tailscale.
  3. Open Fire Remote. The first time, the TV asks "Allow USB debugging?":
     tick "Always allow from this computer", then OK.
  The address defaults to 192.168.137.50. Tap the address at the top to change it.

WHAT IT DOES
  - Instant keys through scrcpy-server (green dot), like the laptop app. Amber = basic mode (slower ADB keys).
  - Stays connected while you switch apps (notification with Disconnect); reconnects by itself
    after drops and network changes. Disconnects after 10 minutes in the background.
  - The phone's volume buttons control the TV while the app is open (... menu to turn off).
  - Hold OK / Back / Home / Menu for a long-press; arrows, volume and seek repeat while held.
  - Apps: list and open the TV's apps. Type: everything typed (or dictated) is mirrored on the TV;
    the send key presses Enter.

NEW IN 1.1
  - Favorites row (up to 6): star apps in the Apps list, or + > Add a website (opens in Sofa TV Browser).
    Long-press a tile to remove it.
  - Touchpad (mouse button next to Apps): a real cursor on the TV. One finger moves, tap clicks,
    two fingers scroll, two-finger tap = Back. To drag: hold Click and move with another finger.
    Needs instant mode (green dot).
  - Notification: Play/pause and Back without opening the app.
  - Power: puts the Stick to sleep, or wakes it.

NEW IN 1.2
  - Settings (... menu): theme (follow phone / dark / light), interface size, language, background time,
    phone volume buttons, vibration, keep screen on, touchpad speed and scroll direction, ADB key reset.
  - Languages: English, French, Arabic (right-to-left), German, Spanish.
  - Bottom corners of the remote: see the TV screen (still or live screenshots) and close the app on the TV.
  - Finds the Stick again by itself if the hotspot gives it a new IP (also "Find the TV" in the address dialog).

REBUILD (only needed for changes)
  Needs JDK 17+ and the Android SDK (platform 36, build-tools 36.0.0). In this folder: gradlew assembleRelease
  Keep signing/fireremote.jks: Android only installs updates signed with the same key.

CREDITS
  scrcpy-server 5.0.1 by Genymobile (Apache License 2.0), bundled for instant keys.
  dadb by mobile.dev (Apache License 2.0), the ADB client.

NEW IN 1.3
  - Real app logos from the Fire TV on favorite tiles and in the Apps list (TV banner or icon).
    They load the first time you open Apps; refresh there after installing new apps on the TV.
  - Settings > Buttons: tap any button on the small remote map to give it another action
    (touchpad, close app, screen peek, Apps, Search, ...) or hide it. Button size slider.
  - D-pad swipe (Settings > Controls): slide anywhere on the D-pad to move like the Amazon app;
    longer slides move more; rest your finger to keep going. Taps still work as before.
  - The logo helper's source is in tvhelper/ (build with tvhelper/build.sh).

NEW IN 1.4
  - ... menu > Remote buttons: the same as the laptop app's More > Remote buttons. Choose what the Fire TV
    remote's Netflix, Prime Video, YouTube, Disney+ and TV buttons do (TV also when held), through FireKeys
    on the Stick: Normal, Last app, Sleep, any TV app (with its logo) or a link. Each pick is saved on the
    TV at once and read back. The status line shows whether FireKeys is running, and warns if Sleep is
    set but FireKeys isn't device admin yet.

NEW IN 1.5 - laptop control (with Hotspot Watchdog v2)
  Off by default: Settings > Laptop > Laptop control. Without it the app is exactly as before.
  - Pair: on the laptop, tray icon > Phone remote > Pairing QR, then Pair with QR on the phone
    (or scan it with the camera app, or Enter manually / paste the hwd://pair link). Test checks it.
  - Power button: Fire TV sleep (default), laptop sleep / hibernate / auto, TV + laptop, or Ask each time.
    TV first, then the laptop. "Laptop in use" offers Force (asks once more).
  - ... menu > Laptop: lock state, battery, activity, uptime, hotspot devices (unknown ones flagged),
    Lock, sleep timer, bedtime, keep awake until, study mode, media, volume, mute, clipboard, report.
    The status refreshes every 5 s only while that screen is open.
  - Quick Settings tile "Lock laptop" (Settings > Laptop > Add the tile) and share sheet
    "Send to laptop clipboard" (only while laptop control is on).
  - Hidden Admin screen: tap the version in Settings 7 times, then fingerprint or PIN. Uses the admin key:
    instant lock / sleep / hibernate / panic, hold-to-confirm restart and shut down, mute, pause the
    phone remote 1 h, cancel, the last 20 log lines, forget the admin key.
  Every request is signed (HMAC, API.md) and sent exactly once; token and admin key are encrypted with
  a key from the phone's keystore. Code: PcCore.kt (protocol), PcLink.kt, LaptopUi.kt, LaptopSettings.kt,
  LaptopEntry.kt (tile + share). Tests: PcCoreTest.kt.


NEW IN 1.6
  - Laptop touchpad (Laptop screen > Touchpad): the phone drives the laptop's mouse through Hotspot Watchdog.
    One finger moves, tap = left click, two fingers scroll (also sideways), two-finger tap = right click.
    To drag: hold Left click and move with another finger. Speed and scroll direction follow Settings > touchpad.
    Needs Hotspot Watchdog with the touchpad (tray > Phone remote > Touchpad from phone); refused while the
    laptop is locked, away or paused. Disconnects when you leave the screen or the app.


NEW IN 1.7 - devices, Send to TV, updates
  - Devices (tap the name at the top, or Settings > Devices): saved Fire TVs and other ADB devices, tap one to switch.
    Search scans the phone's Wi-Fi (ports 5555, and 5560 for Fire System) and lists what it finds, ready ones first.
    The search handshake stops before offering the phone's key, so other TVs never show "Allow USB debugging?";
    the prompt only appears on the device you pick. Rename or remove with the ... next to a device.
    Each device is recognized by its serial: if it gets a new IP it is found again by itself (Settings > Find devices
    again automatically). The 1.6 address becomes the first saved device.
  - Fire System (Android TV emulator on a laptop): reached on the laptop's address, port 5560, shown as "Fire System".
  - Share sheet > Send to TV: a link opens on the selected device (its app, else Sofa TV Browser); other text is typed.
  - Updates (Settings > Updates): checks GitHub releases of Oussamalxrd/fire-remote when the app opens (at most every
    12 h) and shows a banner. Install downloads FireRemote-Phone-<version>.apk, checks package, version and signing key,
    then hands it to Android's installer. First time: allow Fire Remote to install apps. Forks: change Updater.REPO.
  Code: Devices.kt (storage, search, probe), DevicesUi.kt, Updater.kt. Tests: DevicesTest.kt, UpdaterTest.kt.


NEW IN 1.8 - finds the TV again
  - A TV whose address has changed is found again by itself, also if it is still starting. The app searches at once,
    then again after 5 to 20 seconds, only on Wi-Fi or Ethernet and only while it is open.
  - Search takes over the new address of a saved device, says so, and connects if it is the chosen one. It asks the
    addresses that gave no answer a second time, for longer, shows results as they come, and takes less than 8 seconds.
  - If another device got the TV's old address, the saved TV keeps its name and is looked for.
  - "Allow the request on the TV" only appears if a device answers there.
  - Settings > About: source code and license.
  - The debug build is its own app, "Fire Remote Test", with its own settings and ADB key. It stands next to the real
    app and doesn't update itself.
  Code: Finder.kt (when and how to search), Devices.kt, TvLink.kt. Tests: FinderTest.kt, FakeTv.kt, DevicesTest.kt.


NEW IN 1.8.1 - updates on Android 9, 10 and early 13
  - There, 1.7 and 1.8 refused every update as "not a valid Fire Remote update": these versions of Android read the
    signature of a downloaded file only if GET_SIGNATURES is asked for too. 1.8.1 asks for both. If there is still no
    signature to read, Android's installer decides; it refuses another key itself.
  - A phone with this problem needs 1.8.1 installed by hand once, over the old version, without uninstalling.
  Code: Updater.kt. Tests: UpdaterTest.kt.

