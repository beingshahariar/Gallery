# Gallery

Native Android gallery, written in Kotlin and Jetpack Compose. Offline-first media browsing and screenshot organization.

Development snapshot: not yet a verified production release. See docs/RELEASE_CHECKLIST.md. The Android build workflow compiles, lints and uploads a debug APK artifact on main. Publishing is a separate manual action requiring a stable signing key and completed device acceptance tests.

Build with JDK 17, Gradle 8.9 and Android SDK 35: gradle :app:assembleDebug :app:lintDebug :app:testDebugUnitTest.
