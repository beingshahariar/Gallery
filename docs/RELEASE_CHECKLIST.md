# Pixel release acceptance gate

## CI testing release
- Compile, Android Lint and unit tests pass for exact release commit.
- Verify ARM64 and universal APK certificates, checksums, version code and public asset upload.
- Preserve previous tags and assets; label debug-signed builds as testing releases.

## Production gate (not yet satisfied)
- Owner-controlled persistent signing key in secure storage. Never commit a private key or password. Supply GALLERY_KEYSTORE, GALLERY_STORE_PASSWORD, GALLERY_KEY_ALIAS and GALLERY_KEY_PASSWORD securely for release builds.
- Confirm certificate continuity against the installed APK before updating. A new signing key cannot repair incompatibility with a previously different debug key. Do not instruct users to uninstall without verified backup of all private media, including Private Trash.
- Test actual Pixel 8 and later devices: partial access, denied/revoked permissions, large libraries, process recreation, low storage, corrupted media, app locking, encrypted photo/video and reversible Trash.
- Verify nested Back, rapid/non-adjacent tab motion, selection, pinch zoom, video lifecycle and sheet dismissal. Test large text, TalkBack, contrast, system animation scale and system insets.
- Measure startup, frame timing, scrolling, memory and thermal behavior with Macrobenchmark/Perfetto; report actual measured numbers only.
- Test an in-place signed update with populated Vault and Private Trash; verify no media loss.
- Production builds must be non-debuggable, signed with owner key, and pass real-device acceptance. Do not equate CI success with production readiness.
