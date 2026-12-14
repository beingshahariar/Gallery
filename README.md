# Gallery

Native Kotlin/Jetpack Compose gallery, optimized for Google Pixel 8 and newer Pixel devices. Offline-first browsing, screenshot organization, independent saved layouts and encrypted Private Vault with separate Trash.

[Testing APK releases](https://github.com/beingshahariar/Gallery/releases) — ARM64 recommended on Pixel. These are debug-signed testing releases, not production-certified builds. Never uninstall with unbacked-up private media (including Private Trash); uninstall destroys the local encryption key. Restore private Trash items to Vault first and export to a safe location. Signing keys vary between historical builds.

Build with JDK 17, Gradle 8.13 and Android SDK 36:
```sh
gradle :app:assembleDebug :app:lintDebug :app:testDebugUnitTest
```

Main CI runs compilation, lint and unit tests, then verifies and publishes testing APKs and SHA-256 checksums. See [release checklist](docs/RELEASE_CHECKLIST.md) and [audit findings](docs/ENGINEERING_AUDIT.md).
