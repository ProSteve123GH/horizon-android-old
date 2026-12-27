# Keeping the Android fork in sync

This fork has two upstreams:

| Upstream | Remote | What it supplies |
| --- | --- | --- |
| [Vasysik/horizon-android](https://github.com/Vasysik/horizon-android) | `upstream` | Android packaging, JNI bridges, touch input, Android launcher and Android-specific fixes |
| [ludovic111/horizon](https://github.com/ludovic111/horizon) | usually reached through an Android merge | The Rust engine, protocol, renderer and game code |

Only `origin` (`ProSteve123GH/horizon-android-old`) is a push target. Never push to
either upstream, never force-push and never rewrite published fork history.

## Routine update

```sh
git switch android
git fetch upstream
git log --oneline android..upstream/android
git diff --stat android...upstream/android
git merge --no-ff upstream/android
```

Before merging, review the changes that touch this fork's surface:

- `crates/horizon-client/src/android/` and `android_main.rs`;
- `crates/horizon-client/src/official_install.rs`;
- `packaging/android/` and `.github/workflows/android-dev.yml`;
- `tools/android_*.py`;
- `docs/android*.md` and `docs/android-upstream.json`.

Resolve Android module paths and bridges explicitly. Preserve the Compose
launcher, the import/repair code, the dev application ID and the dev workflow.
The classic Rust launcher was removed (it is no longer part of this fork), so do
not re-add it when resolving an upstream merge. Do not copy files from upstream
when a merge can preserve authorship. Do not merge experimental upstream
branches automatically; review a stable `android` revision or a specific release branch.

## Engine update to Minecraft 26.4.1 (dev/26.4.1)

The engine update to Minecraft 26.4.1 is recorded below and in
[android-upstream.json](android-upstream.json) (the `engine_update_26_4_1` object).

- Branch: `dev/26.4.1`
- Fork base commit: `87183fd8edad106a7fc0b51728c4a69f8990cc16`
- Upstream: `https://github.com/horizon-rust/horizon` (remote `engine`), branch `main`,
  commit `96b2b56dab85cd163bf973555081796f803b7526`
- Merge base (previous upstream baseline): `9f42064c11efe7ef3e5ed2baad7ddc2a3b36eea0`
- Merge commit: `ce5d371d899f5afc5f1a3b61e59229f68ad075dc` ("Merge engine/main into dev/26.4.1"),
  parents `87183fd8edad106a7fc0b51728c4a69f8990cc16` and
  `96b2b56dab85cd163bf973555081796f803b7526`
- Upstream commits on top of the merge base: 25334
- Fork commits on top of the merge base: 421
- Files changed by the merge (`ce5d371d89^1..ce5d371d89`): 14643
- Conflicts resolved: 473
- Post-merge commits on `dev/26.4.1` from `ce5d371d89` to HEAD: 16 (including a temporary
  diagnostic commit `06c974633a` that was replaced in `4056ffb2a6`)
- Verified head: `4056ffb2a615a6559a9854f74c2a63780dbb6f48`

Status: merged on `dev/26.4.1` and verified by CI. It is not yet merged into `android`, and
`dev/android-launcher-overhaul` stays paused/unmerged.

### Conflict resolutions and adaptations

- Took the upstream 26.4.1 engine and workspace, carried the fork's Android patches onto
  upstream's reorganized modules, and re-added fork-only crates to the workspace. `launcher/`
  stays removed and excluded from the workspace.
- Restored the fork's `packaging/android/test-support/launcher-logic/src` from pre-merge
  `87183fd8ed`: the merged upstream launcher logic pulled in a desktop-only dependency closure
  (dist, jars, game_shader_api, wasm SDK records, rustls-native-certs, reqwest,
  horizon-release-sign). The one engine API drift, `horizon_port_pack::net::redacted`, was
  replaced with a local helper.
- `crates/horizon-android/build.rs` now generates `game_modules.rs` (via
  `horizon_game_discovery::declarations`) and the native mod API client files (via
  `horizon_mod_api_gen::generate(..., Target::Client)`) into its own `OUT_DIR`, mirroring
  `crates/horizon-client/build.rs`; `horizon-game-discovery` and `horizon-mod-api-gen` were
  added as build-dependencies.
- `crates/horizon-android/Cargo.toml` gained the gameplay dependencies the shared source compiles
  against (`horizon-gameplay`, `horizon-mod-package` with features
  `["index","junction","runtime-process"]`, `horizon-mod-runtime`, `horizon-client-gameplay`,
  `horizon-guest-stack`, `horizon-engine-slots`, `horizon-client-lib`, `horizon-command`,
  `horizon-java-properties`, `horizon-mod-api-macros`, `tungstenite`, `fs4`, `cap-std`,
  `cap-fs-ext`, `crc32fast`, `unicode-bidi`) and empty feature names used by
  `cfg(feature = ...)` in the shared source (`upstream-parallel-mobs`, `state-digest`,
  `system-allocator`, `mob-tick-bench`, `commands-bench`, `structures-reach-bench`,
  `alloc-count`, `alloc-census`, `tracker-send-bench`).
- The old WebAssembly `horizon-mods` gameplay runtime integration was dropped:
  `crates/horizon-client/src/game/server_mods.rs` hooks are no-ops and upstream's mod runtime
  dispatches server events. `crates/horizon-mods` is kept for the Android catalog/registry code.
- `crates/horizon-client/src/game/mods/mod.rs` (from upstream) replaced the old fork
  `game/mods.rs`. Entry internals (`dedicated_arguments`, `runtime_environment`,
  `code_startup_refused`, `code_refusal`) were made public for the cdylib;
  `runtime_environment::capture` became idempotent and is called from the Android
  `Options::read_arguments` launch path.
- Shared-source API adaptations: `HudBatch::new(window, GuiScale)`, `GuiPointer` struct
  (`.input()`), `HeldKeys::raw`, `Remote::break_progress()`, `PendingUploads::bytes()`,
  `hotbar_into_with_attack_side`, `ArgType::Vec2 { center: true }`, `debug_widgets::lightmap`,
  `Game::native_text_width(&HudBatch, &str)`,
  `GameRules::bool_at(vanilla::REDUCED_DEBUG_INFO)`, `Vec3` conversion in deflect, borrow
  scoping in `player_navigation_glue`, `super::ray_box` + `entity_interaction_range()` in
  `lan_pvp`, and `Event::ModSettings` dead variants removed after upstream's Mods screen rework.
- Compiler warnings: the build now produces zero compiler warnings (fixed dead-code warnings in
  `horizon-guest-stack` (`REQUIRED` cfg-gated), `horizon-mod-package` (`Cleanup.data` allow),
  `horizon-client` android instances/shared_storage, unused re-exports in
  `game.rs`/`api_values.rs`/`dedicated/mod.rs`, unused `bytes` in `android/backup.rs`).
- Release audit: `tools/check_android_release.py` tightened the `aws_key` pattern from
  `AKIA[A-Z0-9]{16}` to `(?<![A-Za-z0-9])AKIA[A-Z0-9]{16}(?![A-Za-z0-9])` because
  `unicode_names2` 2.0.0 (new `horizon-core` dependency used by `character_names.rs`) embeds a
  concatenated Unicode character-name phrasebook that matched the old pattern at offset 31733208
  of `lib/arm64-v8a/libhorizon_android.so`. Two regression tests were added in
  `tests/test_android_release_audit.py`.
- Harness updates: `tools/test_android_content.py` now points at
  `crates/horizon-assets/src/zip.rs` with a `resource_source::metadata_fingerprint` shim;
  `tools/test_android_servers.py` imports nbt from `horizon_platform::world::nbt`;
  `.github/workflows/android-source.yml` and `packaging/android/source-checks.yml` source job
  `timeout-minutes` changed from 15 to 30 (the post-job 4.3 GB cache save hit the 15-minute
  limit after all 18 steps passed).

### Checks

Local checks (the container has no Rust toolchain, and the 2.4 GiB cgroup memory limit prevents
compiling `horizon-client` locally, so `cargo fmt --all --check` and
`cargo check -p horizon-android` were not run locally; CI's build was the compile check):

- `python3 -m unittest discover -s tests -p 'test_android_release_audit.py'` -> 10 tests OK
- `python3 -m unittest discover -s tests -p 'test_android*.py'` -> 37 tests OK
- `python3 tools/check_public_tree.py` -> Public tree check passed.
- Local `cargo check -p horizon-client --lib` was not possible: rustc was killed by the 2.4 GB
  memory limit (maxrss 2392084 KB). CI was the compile oracle.
- Not done: no on-device/emulator testing of the 26.4.1 APK.

CI (both passed on `4056ffb2a6`):

- Android source checks: GitHub Actions run 51751155585,
  https://github.com/ProSteve123GH/horizon-android-old/actions/runs/51751155585, conclusion
  `success`, updated `2026-12-25T08:06:37Z`. All 18 `android-source.yml` harness steps pass,
  including the previously failing content, servers, appearance, instances, worlds,
  performance_presets, launcher_appearance, screenshots, shared_storage, touch_layouts, backup
  and unified_hmod scripts, plus `git diff --check`, `check_public_tree.py --history`, the
  `test_android*.py` unittest discovery and the workflow copy `cmp` check.
- Horizon Android dev APK: GitHub Actions run 51751151528,
  https://github.com/ProSteve123GH/horizon-android-old/actions/runs/51751151528, conclusion
  `success`, updated `2026-12-25T08:52:18Z`.
  - Artifact: `horizon-dev-224-arm64-v8a` (72,686,616 bytes), created `2026-12-25T08:51:54Z`.
  - Release asset: `Horizon-Android-dev-arm64-v8a.apk` (75,172,983 bytes), sha256
    `db879f2fe6859b40073aa7af1abff80437e7f2cf661d09fa20addc04f76bc8c4`, published to release
    `dev-latest`.
  - `BUILD.json`: commit `4056ffb2a615a6559a9854f74c2a63780dbb6f48`, branch `dev/26.4.1`, abi
    `arm64-v8a`, profile `release`, package `dev.horizon.android.steve.dev`, version_code 1224,
    experimental true, signing "repository secret", built_at `2026-12-25T08:51:51+00:00`.

No on-device or emulator testing of the 26.4.1 APK has been done.

## Updating the Compose launcher PR

PR #56 was merged as a normal merge commit. If the PR branch changes:

```sh
git fetch upstream pull/56/head:upstream-pr-56
git switch dev/android-compose-import
git merge --no-ff upstream-pr-56
```

Keep the later upstream account, wardrobe and input fixes. Re-check the Compose
screens against `LauncherActions`, `Snapshot` and the JNI declarations; a
renamed bridge field is a compile error in Kotlin, not a Rust error. Record the
new merge commit in [the fork notes](android-fork.md).

## Workflows

Upstream deployment workflows stay inactive in this fork. The only active
Android build workflow is `.github/workflows/android-dev.yml`; its source copy is
`packaging/android/dev-builds.yml`. Keep them identical:

```sh
cmp .github/workflows/android-dev.yml packaging/android/dev-builds.yml
```

The dev workflow must not publish GitHub Releases, send Discord messages or
upload signing keys. It prefers `ANDROID_DEV_KEYSTORE_BASE64`; the cached key is
only a fallback and is never uploaded as an artifact.

## Registry distribution

As of 2026-12-23, the mod registry is reached through the signed list at
`https://dl.playhorizon.dev/dist/registry.json` (the index is fetched from
`https://dl.playhorizon.dev/mods/objects/<sha256>`) and its repository is
[horizon-rust/horizon-mods on GitLab](https://gitlab.com/horizon-rust/horizon-mods).
This fork fetches the index through that list and keeps the legacy
`https://horizon-rust.github.io/horizon-mods/index.json` as a fallback. It
verifies the list's SHA-256 and size pin and the index's per-file checks, but not
the list's signature yet. Follow-up: sync upstream's distribution verification.
The file URLs inside the index are unchanged: they are still GitHub release
assets.

## Checks before pushing

Run the checks that match the change. A full Android merge usually needs:

```sh
cargo fmt --all --check
cargo check -p horizon-android
cargo test -p horizon-client --lib --no-default-features --features android-test minecraft_import
python3 -m unittest discover -s tests -p 'test_android*.py'
python3 tools/check_public_tree.py
python3 - <<'PY'
import yaml
for path in ['.github/workflows/android-dev.yml', 'packaging/android/dev-builds.yml']:
    yaml.safe_load(open(path))
PY
```

A local Android SDK/NDK is required for `tools/android_build.py`. When it is not
available, push the branch and let the dev workflow compile the Kotlin/Compose
side. Download the arm64 artifact, inspect `BUILD.json`, and state clearly in the
PR or report that the APK was compiled but not device-tested.

## Recording the merge

Update `docs/android-upstream.json` when the engine baseline changes, and update
[the fork notes](android-fork.md) when the Android upstream or PR #56 changes.
Record:

- the upstream commit or PR head;
- the merge commit on the fork;
- what conflicted and how it was resolved;
- which checks ran locally;
- which checks ran only in CI;
- any feature that exists only in the removed classic Rust launcher (there
  should be none).

Do not claim a device test, a frame-rate result or a gameplay validation that did
not happen.
