# Contributing to SamvegaPod

SamvegaPod is an independent fork of [AntennaPod](https://github.com/AntennaPod/AntennaPod), licensed under GPL-3.0.

## Reporting Bugs & Requesting Features
- Search [open](https://github.com/Samvega1984/SamvegaPod/issues) and [closed](https://github.com/Samvega1984/SamvegaPod/issues?q=is%3Aissue+is%3Aclosed) issues on the SamvegaPod repository.
- Include your app version, Android version, device model, and steps to reproduce (plus crash logs from the **Report bug** screen if available).
- Use the issue templates in `.github/ISSUE_TEMPLATE/`.

## Building from Source
1. Clone this repository: `git clone https://github.com/Samvega1984/SamvegaPod.git`
2. Open the project in Android Studio, or build from the command line:
   ```bash
   ./gradlew :app:assemblePlayDebug
   ```

## Checks & Tests
- Run unit tests: `./gradlew testPlayDebugUnitTest`
- Run style and lint checks: `./gradlew checkstyle lint`
- Checkstyle rules live in [config/checkstyle/checkstyle.xml](https://github.com/Samvega1984/SamvegaPod/blob/samvegapod/config/checkstyle/checkstyle.xml).
- Only edit English string resources in `ui/i18n/src/main/res/values/strings.xml`.
