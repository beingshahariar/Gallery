# Engineering audit — baseline v1.0.18

Baseline commit: 4c06969c0c56c27ccb93af5f526f55ff5c72a476. Pixel 8 and newer are the target. This is a static source/CI review, not a real-device test.

| Severity | Evidence and reproduction | Disposition |
|---|---|---|
| Critical | android.yml assembles debug APKs on ephemeral runners. Historical certificate digests differ. Attempt update from an earlier build. | Open: owner-held stable signing key and safe migration required. Never uninstall before exporting all Vault and Private Trash media. |
| High | MainActivity held only one parent. Open folder, Search, then Trash; Back lost original folder. | Nested detail history implemented; unit test added. |
| High | MediaRepository cursor loop ignored cancellation; MainActivity could retain prior list on permission exception. Revoke media access during use or refresh a large library. | Cooperative cancellation and clear cached media on denied access. |
| High | VaultScreen operations accepted stale target IDs and did not explicitly distinguish active/Trash operation scope. | Validate IDs and operation scope; ciphertext-only storage and collision tests retained. |
| Medium | GalleryPlayback polled even in background and after MediaPlayer error. | Foreground/active gate and stop polling on error. |
| Medium | Vault exit secure-window delay was shorter than transition. | Extend protection past motion duration; runtime verification required. |
| Medium | Repeated item fade staggering during lazy scrolling. | Remove stagger, preserve item animations. No measured FPS claim. |
| Medium | Large MainActivity mixes navigation, rendering and operations; alpha Material3 dependency. | Open: staged architecture extraction and compatible dependency evaluation after regression tests. |
| Medium | Vault preview allocates decrypted image byte arrays in memory. | Open: memory profiling and bounded decode; do not write plaintext to disk. |
| Medium | No instrumentation or macrobenchmark module. | Open: device/emulator QA and performance tests. |
| Low | README and acceptance checklist stale. | Updated build instructions and explicit production gate. |

CI checks compile/lint/unit tests only. Actual Pixel 120 Hz rendering, gestures, permissions, process death, security, and signing migration are not verified by this review. No redesign, encryption format change, permission bypass or older-release replacement.
