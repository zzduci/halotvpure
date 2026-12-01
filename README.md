# HaloTV 4.0 source

HaloTV is a derivative of [Aerial](https://github.com/pengchujin/aerial-tv), not an official upstream release. Original copyright and MIT license are retained; see LICENSE and NOTICE.md.

This archive contains the Standard / Guard (`app/`) and Lite (`lite/`) source, resources, host-side tests and tooling for the official 4.0 release. Independent distribution is the default. Standard/Guard use `app.halotv.launcher`, code 315; Lite uses `app.halotv.launcher.lite`, code 160.

## Build

Use JDK 17 and Android SDK 36. Set the local Android SDK location through `local.properties` or your environment. Release signing is private and excluded. For your own builds, create `local/independent-signing.properties` with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` pointing to your own keystore; never commit it. A build signed with another key cannot replace an official installation.

```
./gradlew :app:assembleStandardRelease :app:assembleGuardRelease :lite:assembleRelease
./gradlew :app:testStandardDebugUnitTest :app:testGuardDebugUnitTest :lite:testDebugUnitTest --no-parallel --max-workers=1
```

Use the existing independent signing configuration for an upgrade with the same certificate. Without that configuration the local build falls back to the debug key. The old 3.2.x release notes are historical. See docs/ARCHITECTURE.md for source navigation and docs/HALOTV-PERMISSIONS.md for feature permissions. Upstream Aerial installer scripts require an explicit opt-in. Use tools/halo-guard.sh for the independent HaloTV desktop guard.

[Website](https://halo-tv.pages.dev/) · [Releases](https://github.com/Null9797/halo-tv/releases)
