# Horizon Android fork

This repository is an unofficial Android fork of
[Vasysik/horizon-android](https://github.com/Vasysik/horizon-android), which in
turn packages the Rust [Horizon engine](https://github.com/horizon-rust/horizon).
The fork keeps upstream authorship and history. It does not replace the
upstream repository and does not publish GitHub Releases automatically.

## Lineage

Horizon Android continues the Android packaging of
[Vasysik/horizon-android](https://github.com/Vasysik/horizon-android) with its
upstream authorship and history preserved. The engine it packages is
[horizon-rust/horizon](https://github.com/horizon-rust/horizon).

## What this fork adds

| Area | Change |
| --- | --- |
| Launcher | Merged [upstream PR #56](https://github.com/Vasysik/horizon-android/pull/56), the Jetpack Compose launcher and its JNI bridge. The classic Rust launcher has been removed from this fork; the shared logic modules the Android cdylib and CI harnesses still use live in `packaging/android/test-support/launcher-logic/`, and the Compose launcher is the only launcher. The `:game` process starts the world directly. |
| Minecraft reuse | Import an existing Minecraft 26.4.1 folder or ZIP through Android's Storage Access Framework, verify it against the engine pins and download only missing files. |
| Game files location | The player-facing files (worlds, mods, packs, shader packs, options, servers, screenshots, instances and shareable reports) live under `Instances/Default` or `Instances/<name>` with stable `pN` markers, plus `Controls/<pN>/android-touch-layouts.json` for launcher snapshots. They are stored in `Horizon-Android` on shared storage (Settings → Storage → Game files location, recommended internal storage) or in app storage; the user picks in a two-option chooser and grants the storage access Android shows. A one-time prompt offers the move on first launch. Everything private stays app-private. |
| Repair | A **Repair missing files** action on the installed state verifies the prepared resources and redownloads missing or damaged Minecraft files. |
| Dev identity | CI builds use `dev.horizon.android.steve.dev` and the label **Horizon Android Dev**, separate from a release install. |
| Dev builds | `.github/workflows/android-dev.yml` builds an arm64 APK on fork branches and can build all ABIs on dispatch. |
| Native mods | Import-only `.hnmod` machinery: bundles are validated, stored, listed and removed in the launcher, and the APK ships a trampoline loader that picks the stock or a modded game library on every start (with a crash guard). No build service exists for this fork, so nothing compiles or runs a native mod yet; see [docs/android-native-mods.md](android-native-mods.md). |
| Docs | Import, fork, upstream-sync and dev-build notes are in this directory. |

## PR #56 status

PR #56 (`compose-launcher`, by `maciasdav`) was still open upstream when this
fork merged it. The merge is local to this fork (merge commit `8667de85a`);
nothing was pushed to `Vasysik/horizon-android`. The conflict resolution kept
the later upstream Android fixes for accounts, wardrobe and input. The Compose
launcher and the Rust game still share the same controller bridge and prepared
installation.

If upstream changes PR #56, do not rebase published fork history. Merge the
updated PR branch, resolve the Android files again and record the result.

## Compose launcher coverage

The Compose launcher covers Play, install/import progress, Skins, settings,
profiles, saved accounts and Ely.by sign-in, content and diagnostics. The
skin/cape gallery and account controls use the same shared Rust wardrobe and
account APIs that the classic Rust launcher used. The classic Rust launcher has
been removed from this fork: the game process no longer carries launcher pages,
and starting it without a play request finishes the activity back to the
Compose launcher. The shared logic modules the Android cdylib and the Android CI
harnesses still use now live in `packaging/android/test-support/launcher-logic/`;
the Compose launcher is the only launcher. The game itself always runs as a
client of the server thread or a remote server; the Compose launcher does not
change that architecture.

## 2026-12-23: Horizon Deck launcher overhaul

`dev/android-launcher-overhaul` carries the Horizon Deck redesign of the Compose
launcher on top of the merged PR #56 work. Its commits are on that branch and are
pending merge to `android`; `android` itself does not have them yet.

- The launcher uses shared tokens in `Design.kt`: `HorizonSpacing`, `HorizonSizes`
  (touch, row, hero and icon targets, page and sheet max widths),
  `HorizonElevation` (flat, raised, overlay) and `HorizonMotion`. Flat tonal
  surfaces replace heavy shadows, and the shell, Play dashboard, content and
  gallery screens and settings pages were reorganized around them.
- The full-screen touch layout editor draws on an opaque surface, so it no longer
  overlaps the Settings page behind it.
- The storage dialog keeps the recommended action in front when the shared folder
  already has files, shows a percentage while files move, labels each backup with
  a friendly date beside its raw name, and explains the all-files access request
  in one line.
- Snackbars on Play sit above the pinned Play action; content screens distinguish
  loading from an empty result; light-theme container colours have more contrast;
  and Settings About omits blank Engine and Built lines.
- The mod registry index is fetched from Horizon's signed list at
  dl.playhorizon.dev/dist/registry.json, which pins the index by SHA-256, with the
  legacy horizon-rust.github.io/horizon-mods list as fallback. Mod file URLs still
  come from the index itself (currently GitHub release assets), so
  dl.playhorizon.dev does not host the mod files. The registry repository moved
  to gitlab.com/horizon-rust/horizon-mods.

## Package and signing identity

| Build | Application ID | Label |
| --- | --- | --- |
| Local debug | `dev.horizon.android.steve.dev` | Horizon Android Dev |
| CI dev | `dev.horizon.android.steve.dev` | Horizon Android Dev |
| Public/release | `dev.horizon.android` | Horizon Android |

CI dev builds use `ANDROID_DEV_KEYSTORE_BASE64` when configured. Without it, the
workflow restores or creates a cached fallback dev key. The key is never
committed, uploaded as an artifact or placed in a GitHub Release. Replacing the
key requires uninstalling the old dev app; see
[development APKs](android-dev-builds.md).

## Non-goals

- Running arbitrary Minecraft JAR versions or Java mods.
- Bundling Mojang jars, assets, Java runtimes or LWJGL.
- Publishing an APK automatically to Releases.
- Claiming emulator frame rates are phone performance.
- Merging experimental upstream branches automatically.

See [Minecraft installation import](android-minecraft-import.md) and
[upstream sync](android-upstream-sync.md).
