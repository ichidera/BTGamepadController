# BT Gamepad Controller — 3-device setup

Architecture:
- **PC** — runs `pc_relay/bt_gamepad_relay.py`. Captures your keyboard (buttons)
  and mouse (analog stick), sends state to Phone2 over a socket tunneled
  through `adb forward`.
- **Phone2** (controller) — runs this Android app. Advertises as a real BLE
  HID Gamepad and relays whatever the PC sends it into HID reports.
- **Phone1** (plays the game) — pairs to Phone2 like any Bluetooth controller.
  No app needed on this one.

## 1. Build the APK

From the project root (this directory):

```bash
# Generate the Gradle wrapper (needs `gradle` installed once, system-wide)
sudo apt install -y gradle
gradle wrapper --gradle-version 8.7

# Build
./gradlew assembleDebug
```

The APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

## 2. Install on Phone2

Using the serial you already confirmed (`083851524O005916`):

```bash
adb -s 083851524O005916 install -r app/build/outputs/apk/debug/app-debug.apk
```

## 3. Launch the app on Phone2

```bash
adb -s 083851524O005916 shell am start -n com.btgamepad.controller/.MainActivity
```

Grant the Bluetooth permission prompt on the phone screen (or use `scrcpy`
to see/tap it from your PC — see below). Once running, it will:
- Start advertising as **"Phone Gamepad"** over BLE.
- Start listening on `127.0.0.1:9000` for the PC relay.

Optional — mirror/control Phone2's screen from your PC to tap the permission
prompt without touching the phone:

```bash
scrcpy -s 083851524O005916
```

## 4. Forward the control port

```bash
adb -s 083851524O005916 forward tcp:9000 tcp:9000
```

## 5. Pair Phone1 to Phone2

On Phone1: Settings → Bluetooth → scan → pair with **"Phone Gamepad"**.
It should show up as a controller once paired.

## 6. Run the PC relay

**Linux:**
```bash
cd pc_relay
sudo python3 bt_gamepad_relay.py
```
(root is required so `evdev` can read raw input devices.)

**Windows:**
```powershell
cd pc_relay
pip install -r requirements-windows.txt
python bt_gamepad_relay_windows.py
```
No admin rights needed in the common case. This version uses `pynput`
instead of `evdev` (which is Linux-only) and re-centers your mouse cursor
each tick to emulate the same relative-delta, spring-return stick — your
cursor will visibly snap back to the middle of the screen while it runs,
that's expected. See the docstring at the top of the script for details.

Both scripts speak the same protocol to the same port, so use whichever
matches your PC's OS.

WASD/E/C/Shift/Ctrl/F/G/H/1/2/3/4 map to gamepad buttons; mouse movement
drives the analog stick with spring-return-to-center. Edit
`KEY_BUTTON_MAP` (`CHAR_BUTTON_MAP`/`SPECIAL_BUTTON_MAP` on Windows) in the
relay script to customize freely — indices must stay 0–15 to match the
16-button HID report.

## Notes

- The socket is bound to `127.0.0.1` on the phone — only reachable via
  `adb forward`, never exposed on Wi-Fi/mobile data.
- If Phone2 goes to sleep, Android may throttle/kill the BLE advertiser or
  socket server in the background. Keep the app in the foreground during
  use, or add a persistent foreground `Service` + wake lock if you want it
  to survive screen-off (not included here — say the word if you want that
  added).
