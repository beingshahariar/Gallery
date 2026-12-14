# Gallery Material 3 Expressive

Gallery v1.0.3 adopts official Compose Material 3 Expressive (material3 1.5.0-alpha18) at its root. Photos, Albums, SnapKit, Settings, viewer, Vault, lock, selection, dialogs, bottom sheets and layout pickers inherit the same color, shape, type and motion system. Dynamic color follows the wallpaper on Android 12+ when enabled. Light, dark, system and AMOLED settings remain available. Native biometric prompts and MediaStore confirmations remain system-owned.

Shared expressive spring motion drives press feedback; directional navigation and zoom keep existing custom transitions. Preserve native touch target minimums and font scaling. No additional AI or video dependency.

Acceptance: build, lint and unit tests must pass. On-device checks still needed for TalkBack, large font, reduced animation scale, contrast, edge-to-edge, large media, encrypted playback and gestures. No claim of full accessibility certification or identical Pixel system UI.

Official reference: https://developer.android.com/reference/kotlin/androidx/compose/material3/MaterialExpressiveTheme.composable

Photo editing is delegated to Google Photos via Android ACTION_EDIT for the selected public URI, with installed-editor fallback. Gallery does not upload media; saving and backup are controlled by the external editor. Local media refreshes on return.

The CI runner cannot install Android SDK 37. The build therefore uses SDK 36 and the earlier Expressive-capable alpha18 dependency; this is a testing dependency, not the final 1.5.0 library. CI verification is required.
