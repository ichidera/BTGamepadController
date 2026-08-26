# Changelog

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
