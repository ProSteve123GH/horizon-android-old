# Contributing to Horizon Android

This is an unofficial Android fork of Horizon. Start with small changes and keep
the upstream attribution and history intact. Read [CONTRIBUTING.md](CONTRIBUTING.md)
and [AGENTS.md](AGENTS.md) for the engine's rules.

## Lineage and branches

Horizon Android continues [Vasysik/horizon-android](https://github.com/Vasysik/horizon-android),
which packages the [Horizon engine](https://github.com/horizon-rust/horizon);
upstream authorship and history stay intact. Ordinary Android work targets
the `android` branch. Larger efforts can use a `dev/...` branch (the launcher
overhaul was developed on `dev/android-launcher-overhaul`) and merge back into
`android` once reviewed.

## Built-in addresses

Horizon contacts a few outside services that vanilla does not. Put a new
Horizon service URL or host in `crates/horizon-addresses` (the Horizon layer's
one address list) rather than in a screen, a launcher page or engine code.
`tools/check_addresses.py` scans shipped Rust for hosts and fails when one
appears outside the places `tools/addresses.json` allows; vanilla's own
endpoints are listed there separately.

## Documentation

When behaviour changes, update the current guide in `docs/` that describes
it. Dated release and review notes (`docs/android-0.7.*.md`,
`docs/android-upstream-review-*.md`) are historical records: do not rewrite
them; add a pointer that says what supersedes them instead.

Useful contributions include touch input, Android lifecycle/save recovery,
accessibility, native hardware controllers, resource import/export and profiling
on real phones. For rendering or performance reports, include the phone, Android
version, renderer, resolution scale, render distance and APK/source version.
Emulator FPS does not establish phone performance.

[Report an Android bug](https://github.com/ProSteve123GH/horizon-android/issues/new?template=android-bug.yml)
or send a focused pull request against `android`. Reproduction steps and a short
video often help more than a large log dump. Do not post account/session files,
tokens, private server details, signing keys or complete app data.

See [Android build instructions](docs/android.md#build-developers-only) for the SDK/NDK setup.
Game inputs must be prepared from your own Minecraft installation and stay in
`.local/`. Build products and generated game data never enter Git.

```sh
python tools/android_build.py --abi arm64-v8a --clippy
python tools/android_build.py --abi arm64-v8a
python -m unittest discover -s tests -p test_android_release_audit.py
python tools/check_public_tree.py
```

Touch preferences and the HUD editor live in `crates/horizon-client/src/touch*`;
standard options widgets in `options_ui.rs`; the Android entry point and launcher
in `android_main.rs` and `android/`; the Compose launcher and JNI declarations in
`packaging/android/kotlin/`; game bindings in `game/pad.rs` and
`game/android_input.rs`. Add focused regression tests for input/state changes.
Minecraft installation import tests live in
`crates/horizon-client/src/minecraft_import.rs`.

For upstream fixes, review and merge the relevant upstream branch rather than
copying files: `upstream/android` for the Android fork and `upstream/main` for
the engine. Keep upstream deployment workflows inactive; only the fork dev
workflow uploads APK artifacts. Update `docs/android-upstream.json` and
[the fork notes](docs/android-fork.md). Never merge experimental branches
automatically.

`--release-candidate` produces a non-debuggable local APK, remaps personal build
paths and checks known credential patterns and packaged data paths. This checks
privacy, not permission to redistribute bundled Minecraft resources. Use
`--public` for distribution: it filters the generated table bundle, downloads
original world data/textures from Mojang on the phone, and disables automatic
agent control. See [publication notes](docs/android-publication.md).
