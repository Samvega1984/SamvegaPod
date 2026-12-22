# SamvegaPod

[![GitHub check runs](https://img.shields.io/github/actions/workflow/status/Samvega1984/SamvegaPod/checks.yml?branch=samvegapod)](https://github.com/Samvega1984/SamvegaPod/actions/workflows/checks.yml)
[![License: GPL v3](https://img.shields.io/github/license/Samvega1984/SamvegaPod)](https://www.gnu.org/licenses/gpl-3.0)

<p align="center">
  <img src="ui/common/src/main/res/drawable-nodpi/teaser.png" alt="SamvegaPod banner" width="600">
</p>

SamvegaPod is an independent, customized fork of [AntennaPod](https://github.com/AntennaPod/AntennaPod), the open-source podcast manager for Android.

## What's Different in SamvegaPod
- Independent app identity (`com.samvegapod.app`) and custom SamvegaPod branding/logo.
- Focused upstream bug fixes before custom feature work.
- Customized Android Auto experience with configurable start screen/tab order, custom podcast ordering, grid/list layout toggle, live browse refreshes, native progress/download badges, podcast-aware voice search, and seamless mobile streaming while connected to Android Auto.

## Building SamvegaPod

You can build SamvegaPod like any standard Android Gradle project:

```bash
./gradlew :app:assemblePlayDebug
```

To run style checks and lint:

```bash
./gradlew checkstyle lint
```

## License & Attribution

SamvegaPod is based on **AntennaPod** and is licensed under the **GNU General Public License v3.0 (GPL-3.0)**. You can find the full license text in the [LICENSE](LICENSE) file.

All credit for the original application goes to the [AntennaPod project](https://github.com/AntennaPod/AntennaPod) and its [contributors](CONTRIBUTORS.md). Note that SamvegaPod is an independent fork and is not supported by the AntennaPod team. Please report any issues with this fork on the [SamvegaPod issue tracker](https://github.com/Samvega1984/SamvegaPod/issues).

## Privacy

See the [Privacy Policy](PRIVACY.md) for details on how SamvegaPod handles data and network requests.
