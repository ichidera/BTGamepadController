# Changelog

## [Unreleased] - 2026-08-26 (2)

### Added
- **`pc_relay/bt_gamepad_relay_windows.py`** - Windows port of the PC-side relay.
  - Original `bt_gamepad_relay.py` relies on Linux's `evdev` to read raw input
    devices, which doesn't exist on Windows. The Windows version uses
    `pynput` instead for a global keyboard/mouse hook, requires no admin
    rights in the common case, and needs only `pip install pynput`
    (see `pc_relay/requirements-windows.txt`).
  - Same wire protocol, same TCP port/`adb forward` setup, same default key
    mapping and button indices as the Linux script, so either relay talks
    to `ControlSocketServer.kt` interchangeably.
  - Behavioral difference to be aware of: pynput only exposes absolute
    cursor position, not raw relative deltas like evdev. To emulate the
    same self-centering analog-stick feel, the Windows script warps the
    cursor back to the center of the screen after every move event and
    computes deltas against that center point. Your on-screen cursor will
    visibly snap back to the middle of the screen repeatedly while the
    script runs - this is expected, not a bug.

## [Unreleased] - 2026-08-26

### Fixed
- **Build failure: "Minimum supported Gradle version is 8.7. Current version is 8.5."**
  - Root cause: the project's root `build.gradle.kts` pins the Android Gradle Plugin (AGP) to
    `8.5.2`, which requires Gradle **8.7 or newer**. The local Gradle wrapper was still
    configured for Gradle 8.5, so applying `com.android.application` failed immediately.
  - Fix: added/updated `gradle/wrapper/gradle-wrapper.properties` so `distributionUrl` points
    to `gradle-8.7-all.zip` instead of the 8.5 distribution.
  - No other build files were changed — AGP `8.5.2` and Kotlin plugin `1.9.24` are both
    compatible with Gradle 8.7, so this is a wrapper-only fix.

### Notes for applying this fix locally
- This uploaded project archive did not include a `gradle/wrapper/` directory or `gradlew` /
  `gradlew.bat` scripts (your local checkout at `X:\Github\BTGamepadController` clearly has
  one already, since Gradle 8.5 was running). You only need to overwrite/create
  `gradle\wrapper\gradle-wrapper.properties` in your existing local project with the version
  in this archive — you do **not** need to touch `gradlew`, `gradlew.bat`, or
  `gradle-wrapper.jar`.
- After updating the file, the next Gradle invocation (`.\gradlew build` or an Android Studio
  sync) will automatically download the Gradle 8.7 distribution.
- If you'd rather regenerate the wrapper from scratch instead of hand-editing the file, run
  this once from a machine that has any Gradle version installed:
  ```
  gradle wrapper --gradle-version 8.7
  ```
