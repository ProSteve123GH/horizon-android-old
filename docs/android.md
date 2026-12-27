# Horizon on Android

Horizon Android is a native Rust/wgpu client for Minecraft Java **26.4.1**.
It downloads the required resources on the device and supports single player
and Java multiplayer. It does not run arbitrary Minecraft JAR versions.

## Install and play

1. Install an APK matching the device architecture. Fork dev builds are in
   [development APKs](android-dev-builds.md); upstream release APKs are on
   [Vasysik/horizon-android Releases](https://github.com/Vasysik/horizon-android/releases).
2. Open Horizon and choose **Download Minecraft 26.4.1**, or reuse an existing
   installation with **Import folder** / **Import ZIP**.
3. Wait for resource verification and installation, then choose **Play**.

The first installation downloads approximately 500 MiB, including sounds.
Downloads use official Mojang HTTPS endpoints and pinned hashes. Verified cache
entries are reused after an interrupted download. Subsequent launches can use
the installed resources offline. No PC preparation or Java runtime is required
on the phone. Use a licensed Minecraft account for authenticated servers.

Reusing another launcher's 26.4.1 files is local and optional. Horizon ignores
Java libraries, LWJGL and Java runtimes, copies only the pinned client JAR,
asset index and asset objects, and downloads anything missing. See
[Minecraft installation import](android-minecraft-import.md). Android 11+ may
block access to another app's private `Android/data` directory; export a ZIP or
use **Download** in that case.

Worlds, profiles, resource caches and account data use app-private storage.
Updating with the same signing certificate preserves them; uninstalling the app
or clearing its storage removes them.

| APK architecture | Minimum Android | Manual native-library loader |
| --- | --- | --- |
| `arm64-v8a` | 9 / API 28 | Included |
| `x86_64` | 9 / API 28 | Included |
| `armeabi-v7a` | 8.1 / API 27 | Not included; experimental legacy build |
| `x86` | 8.1 / API 27 | Not included; experimental legacy build |

A matching CPU architecture alone does not establish graphics-driver or memory
compatibility. Legacy GPU testing remains in progress. When a shared atlas cannot
fit the adapter, Android reduces static atlas sprites while retaining font pixels,
dynamic slots and the separate terrain texture arrays.

## Skins, capes and Ely.by

The Compose launcher's **Skins** tab uses the shared wardrobe APIs. Import
PNG skins/capes, keep a local gallery and preview them on a Classic/Slim model.
Local choices affect your own view; explicit cloud actions change a supported
provider's profile. The account chip opens **Saved accounts** for switching
between saved Microsoft/Ely.by accounts or Offline, and **Sign in with Ely.by**
is available beside Microsoft sign-in. See
[appearance and account capabilities](android-appearance.md) for cloud
restrictions and the frontend-independent game contract.

## Launcher

The first screen is a Jetpack Compose launcher over the Rust controller bridge.
The game runs in a separate `:game` process as an Android `NativeActivity`. The
classic Rust launcher pages were removed; the game process starts the world
directly and returns to the launcher when the player leaves the game.

- **Play:** download or import Minecraft 26.4.1, repair missing resources, and
  launch a world or server.
- **Skins:** import and apply local skin/cape PNGs, preview Classic/Slim, and
  perform explicit cloud actions.
- **Mods:** import Horizon `.hmod` content/WASM packages and native source
  bundles using the catalog, picker or a direct HTTPS URL on 64-bit builds.
  Native source is stored and labeled but is not compiled or executed on
  Android. The catalog index is fetched from Horizon's signed list at
  dl.playhorizon.dev/dist/registry.json, which pins the index by SHA-256, with
  the legacy horizon-rust.github.io/horizon-mods list as fallback; mod files
  download from the URLs the index itself gives. The registry's source
  repository is [gitlab.com/horizon-rust/horizon-mods](https://gitlab.com/horizon-rust/horizon-mods).
- **Packs:** find and install resource packs with checksum verification.
- **Shaders:** find and install shader packs.
- **Installed:** identify content/WASM and native source mods, enable or
  disable runnable content, or remove installed additions.
- **Settings:** rendering mode, resolution, refresh rate, chunk-worker ceiling,
  reusable RAM cache, orientation, aspect, immersive/cutout, instances,
  performance presets, saved servers, launcher appearance, input, offline name,
  server, Game files, World files and diagnostics. Accounts are opened from the
  chip in the header.

Java mod search and modpack import are not available on Android. Fabric, Forge,
NeoForge and Mixin code require native ports; installing their JARs does not make
them executable by this engine. See [Android feature support](android-features.md).

The installer and importer display the current stage: metadata checks, resource
download, unpacking, world-data preparation, touch textures and finalization.
Progress shows MiB or file counts where available. Retry retains previously
verified downloads. **Repair missing files** verifies the prepared copy and
redownloads only what is absent or damaged; it does not install LWJGL.

### Instances

**Settings → Instances** lists the default instance and every instance you
create. On disk, the default is `Instances/Default`; named instances are
`Instances/<named instance>`. Each one is a folder with its own worlds,
settings, mods, packs and shader packs, so changing or deleting one does not
touch the others. Each instance also has a stable `pN` identity (`p0` is the
default), recorded in `android-profile-id.txt`; the display name and last
launch are recorded by `android-profile-name.txt` and
`android-profile-played.txt`. Folder names can change without changing the
identity. The list shows the Minecraft version, storage use, last launch and
what each instance holds. Create, rename, duplicate, launch, or delete an
instance; duplication copies worlds and settings but leaves out logs, caches
and account sessions.
The default instance and the one in use cannot be deleted, and duplicate names
are refused. An instance whose folder disappeared is marked and cannot be
launched or duplicated.

### Accounts

Sign-in opens a browser Custom Tab. The device code is copied to the clipboard
and passed to Microsoft's verification page; a Copy button is also available.
Closing the account panel keeps a pending request active; **Cancel sign-in**
cancels it. Account status distinguishes signed in, signing in and offline use.

Refresh tokens are encrypted with an app-owned Android Keystore AES-GCM key and
kept in private storage. Clearing app data requires signing in again. The current
application registration is a temporary development configuration, not a
project-owned Microsoft/Mojang approval. Production registration remains pending.
Server and anticheat compatibility varies; see [account integration](microsoft-account.md).

## Touch controls

Four schemes combine joystick or D-pad movement with tap or crosshair aiming:

| Movement | Aiming |
| --- | --- |
| Joystick | Crosshair |
| Joystick | Tap to interact |
| D-pad | Crosshair |
| D-pad | Tap to interact |

In tap modes, a short mob tap attacks. A stationary hold commits mining or an
available item/entity interaction. A camera swipe does not immediately consume
held food. After a hold commits, the camera can move while the action continues;
releasing the finger ends it. Changing a mining target starts its own progress.
The mining indicator grows an inner circle towards the fixed outer rim.

Crosshair modes keep Use/Place visible. The optional contextual Interact button
is off by default in tap modes; when enabled it appears for a usable target and
stays visible while pressed. Default joystick movement follows eight Java input
directions; optional 360-degree movement is available in Touch Controls.

Open **Options > Controls > Touch Controls** to select a scheme, adjust
sensitivity, global button size, circle size, F3 text scale, handedness and
Sprint-button visibility. Global button size affects both drawing and hit areas;
individual saved sizes remain editable.
**Auto Sprint** is beside **Auto-Jump** in Controls. Hiding Sprint leaves normal
double-forward sprinting available. The attack indicator uses actual weapon
recovery and can sit left or right of the hotbar.

**Customize layout** edits button position, size and opacity for each scheme.
**Add buttons...** restores built-in controls or adds a **custom key**. Select its
Action to choose a keyboard key, or press a physical key while the picker is open.
For example, a Z button holds Z until its finger is released, using the same
key bindings as a keyboard. Position, size and opacity are editable per scheme.
Up to 32 custom buttons are supported, including duplicate keys. Removing a
custom button deletes that binding; removing a built-in hides it. Done saves;
Cancel/Android Back restores the previous layout. Multi-key macros are not implemented.

The top row includes F3, chat, pause, Options and F5 perspective. The auxiliary
`...` drawer retains F1–F12 and other Java keys. Multiple fingers or **Hold F3**
allow combinations. Menus support taps, list swipes and slider/inventory dragging.
Android Back closes the keyboard first, then the current screen.

### Layout profiles

The launcher stores named snapshots of a touch layout per instance: **Play >
Touch layouts** or **Settings > Game > Touch layout profiles** opens the sheet.
**Edit** opens a dedicated full-screen editor rather than a draft sheet: it
draws the same button PNGs the game uses, lets you drag controls to new
positions and toggle their visibility, and saves the edited snapshot back to
the profile.
**New** snapshots the controls exactly as the game has them right now (control
mode, every placement, button visibility and custom-key positions); applying a
profile switches the instance back to its arrangement, and **Save the current
layout here** overwrites a profile with the game's current arrangement. Rename,
duplicate and delete work on the snapshots only — deleting a profile never
changes the layout itself. **Reset to the default layout** restores the factory
placements and visibility, keeps custom keys with their actions at the factory
grid and clears the active profile.

Profiles are kept for the instance identity in
`Controls/<pN>/android-touch-layouts.json`, while the live
`horizon-touch.json` remains beside the instance's other settings. They apply
instantly to the touch file; a running game reloads them when its touch
controls are next (re)created. Sensitivity, handedness, the dynamic joystick
and the gyroscope are never part of a snapshot. A profile never removes or
rebinds a custom key: a key you added after saving keeps its own placement
when the profile applies, and keys the game no longer has stay removed. Each
card previews the snapshot's controls at their stored positions (outlines are
hidden controls, squares are custom keys).

### HUD margins and orientation

**Options > Accessibility** has horizontal and vertical HUD margins. These inset
passive information such as F3, scoreboard, effects and subtitles. They do not
resize the world, hotbar, inventory, touch controls or their input coordinates.

Launcher settings offer landscape, portrait, reversed orientations and sensor
rotation. Orientation and HUD margins are independent.

### Keyboard and mouse

In launcher Settings, **Automatic** selects keyboard/mouse input when Android reports
both a QWERTY keyboard and a mouse. **Keyboard & mouse** selects it explicitly;
**Touch & Android keyboard** restores touch input. The preference is applied at Play.

The Compose launcher is Kotlin in the main process. The Rust game is an
`android.app.NativeActivity` in the `:game` process, so closing the game does not
destroy the launcher and the two cannot share a winit event loop. Kotlin starts
the Android document pickers and the in-app Game files browser; Rust/JNI provides
the controller bridge, granted import-picker reads, storage checks and the system
keyboard. The system keyboard uses Android's stock text editor and input-method
service through Rust/JNI on the UI thread. There is one engine library in the
APK, not a second copy for the launcher.

Mouse cursor, buttons, wheel and modifiers use the normal desktop input path.
Pointer capture provides relative camera movement and releases in menus or on
focus loss. Touch buttons hide on hardware input in mouse mode and return on a
touch. The system keyboard is available in either mode.

### Physical keypad and Android TV

Open **Options > Controls > Key Binds** and change **Input profile** from
Keyboard to **D-pad / keypad**. The profile is optional and off by default;
its rows support rebinding and Reset just like keyboard bindings. It is saved
per game profile in `horizon-keypad.json`. Existing launcher presets migrate once.

| Default key | Action |
| --- | --- |
| D-pad arrows / numpad 8, 2, 4, 6 | Walk |
| Numpad 7, 9, 1, 3 | Diagonal movement |
| Number row 2 / 8 / 4 / 6 | Look up / down / left / right |
| Number row 1 / 3 | Attack / use |
| 5, numpad 5, Enter or D-pad centre | Jump |
| 0 / numpad 0 | Sneak |
| Number row 7 | Inventory |
| Number row 9 | Next hotbar slot |

All eighteen actions are editable. Opposing directions cancel and diagonals
are normalized to normal movement speed. Number-row keys and numpad keys can
have different actions. Menus retain arrows and Enter. Android TV has a Leanback
launcher entry; TV support is experimental and analog gamepad axes are not connected yet.

### Screenshots

F2 keeps the original PNG in the profile and publishes a copy to
**Pictures/HorizonAndroid** through Android MediaStore. Android 10+ needs no
storage permission. Android 8.1–9 asks for storage permission when first saving;
if access is denied, the profile copy remains available. Gallery publication runs
outside the render thread and reports success or failure in game chat.

Open **Play → Screenshots** or **Settings → Storage → Screenshots** to browse the
originals kept in every instance. The grid samples thumbnails, so opening a large
gallery does not decode every full-size image. Tap a screenshot for a full-screen
preview with pinch zoom, pan, filename, resolution, file size and date. Sharing
uses an app-private, read-only content provider with a temporary URI grant; raw
private paths never reach the share sheet. Deletion asks for confirmation and
keeps working if the file was already removed outside the app. The list can be
sorted newest first, oldest first or by name, and grouped by instance when more
than one instance has screenshots. Removing the original does not remove a copy
already published to Pictures.

## Game files location

Horizon keeps the player's worlds, mods, packs, shader packs, options, saved
servers, screenshots, instances and the shareable reports in app storage
until you move them; you can browse them in the launcher's **Game files**
screen (Settings → Storage & Files → Browse game files). That screen is now a
two-root file manager: **Internal storage** opens the shared `Horizon-Android`
tree and **Private storage** opens the app's private home. In either root you
can create folders, copy, cut and paste, rename, delete after confirmation,
edit small text files, and open images, audio and video through a scoped read
grant. Horizon no longer exposes its own DocumentsProvider to system Files.

**Settings → Storage → Game files location** is a two-option chooser:
**Internal storage** (recommended) keeps those files in
`/storage/emulated/0/Horizon-Android`, a normal folder every file manager can
open directly, while **App storage (SAF)** keeps them in app storage. On first
launch — or while the files are still in app storage — Horizon asks once
whether to move them; the prompt never shows again after either choice, and
denying it keeps the Game files screen fully working as before. The move happens only
after you grant the access Android shows in system settings: All files access
on Android 11 and newer, or the legacy storage permission on Android 9 and 10.
**Move back to app storage** reverses the move from the same chooser.

The storage dialog keeps the recommended action in front. When the shared
folder already holds files, **Back up and use this folder** is the emphasized
choice and **Grant access and move files** stays available below it. While files
move, the dialog shows a percentage next to the progress bar, and the restore
list labels each backup with a friendly date beside its raw file name. Before
Android's all-files prompt, one line explains that Horizon needs the access only
for the shared game folder.

| Moves to shared storage | Stays private |
| --- | --- |
| `Instances/Default` and `Instances/<named instance>`, including `saves/` and every instance's worlds | Prepared Minecraft resources and the engine build |
| `horizon-mods/`, `resourcepacks/`, `shaderpacks/` | Account sign-in and encrypted tokens, session files |
| `Controls/<pN>/android-touch-layouts.json` and instance settings including `horizon-touch.json` | Downloaded Minecraft files, download caches |
| `servers.dat`, `screenshots/` | Logs and crash reports |
| Shareable reports (`horizon-diagnostics-*.zip`, `horizon-performance-*.jsonl`) | Raw diagnostics (logs, traces, exit reports) |
| Instance metadata markers (`android-profile-id.txt`, `android-profile-name.txt`, `android-profile-played.txt`) | Launcher state (instances you had running stay put), accounts |

**Settings → Storage & Files → Backup & restore** creates selective `.tar.gz`
archives. Choose any combination of Instances (worlds, per-instance settings,
mods, packs and shaders), Controls, launcher settings, screenshots and reports;
Horizon writes the archive under the active game-files `backups/` folder and
copies it to a folder you pick through Android's document picker. Restore picks
an archive from anywhere, stages it privately and extracts it; existing files
are left alone unless you explicitly enable **Overwrite**. Entries with
traversal, absolute paths, links or unsupported types are refused without
changing your data, and account sessions, logs and prepared engine files are
never included. The archives are standard gzip tar files readable by other
tools.

The move copies everything, re-reads and compares it byte for byte, and only
then deletes the originals; an interrupted move is rolled back or completed on
the next start. Nothing is overwritten and the destination must be empty. The
older root-level layout and `profiles/profile-N` folders are migrated once
into `Instances/`; launcher touch-layout stores use the corresponding
`Controls/<pN>/` identity. The migration is idempotent:
retrying it accepts identical files, preserves stable IDs and metadata markers,
and refuses conflicting data instead of overwriting it. App-private files stay
private; this layout change does not alter the other storage or permission
semantics.
The marker that records the choice lives in app storage, so if the folder is
deleted the game reports it instead of opening an empty world list, and the
chooser offers re-creating the folder or moving back to app storage. Revoking
the access makes the shared files unreadable; grant it again in system
settings to keep playing, or use **Move back to app storage**.

See [Game files location](android-game-files.md) for details and recovery.

## Rendering, sound and vibration

The launcher exposes actual engine paths: **Vulkan / GPU batching**,
**Vulkan / compatibility** and experimental **OpenGL ES**. Compatibility mode
uses direct terrain draws for drivers with rendering issues. GLES needs ES 3.0+
and the texture/shader limits required by the engine; 32-bit builds default to it.
These modes use the system driver, without bundled ANGLE or Turnip replacements.

Resolution, chunks, frame limits, graphics quality and worker budgets remain game
settings. The launcher does not overwrite them. Its own renderer uses Auto
(Vulkan then GLES) independently, so a failing game API does not lock out settings.

AAudio plays the downloaded official sounds and respects game/category volumes.
The controller Vibration setting controls the phone vibrator for supported game
events, including block destruction. External-controller rumble and adaptive
triggers need a separate backend. Leaving the game returns to the launcher.

## Build (developers only)

Install Rust 1.95 (pinned in `rust-toolchain.toml`), Python 3.11+, Android SDK
platform 36, build tools 35, NDK 28.2.13676358, JDK 17 for Gradle and Gradle 8.14.
Vanilla Minecraft 26.4.1 requires Java SE 25, but Horizon is native Rust and does
not run the Java client. JDK 25 is only for Mojang's Java data exporters;
Gradle 8.14 runs on JDK 17 because Java 25 requires Gradle 9.1 or newer. Android
Studio's bundled JDK 17 is supported for the Gradle side. Prepare the pinned
engine tables privately, then build the required ABI:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android
python tools/android_prepare.py
python tools/android_build.py --abi arm64-v8a --public
python tools/android_build.py --abi armeabi-v7a --public
python tools/android_build.py --abi x86 --public
python tools/android_build.py --abi x86_64 --public
```

Windows discovers `%LOCALAPPDATA%/Android/Sdk` and Android Studio's JDK. Otherwise
set `ANDROID_HOME`/`JAVA_HOME` or pass `--sdk`/`--java-home`. `--gradle` selects a
Gradle executable. The CI dev workflow and its signing setup are described in
[development APKs](android-dev-builds.md). Public APKs are written to
`.local/android/apk/<abi>/horizon-android-public.apk`; signing material stays in
`.local/android/`. Keep the signing key to allow updates over an existing install.

Each APK contains one `libhorizon_android.so`, using the NativeActivity winit
backend and the Rust system-keyboard bridge. `--rust-only` builds it without shared
APK staging; `CARGO_TARGET_DIR` can separate parallel compilation caches. Run Gradle
packaging sequentially. Public builds default to `release`: optimization level 3,
ThinLTO and one codegen unit. Local iteration defaults to optimized `fast` without
LTO. `--profile dev` is for debugging and is rejected for public/candidate APKs.

Public builds include only allowlisted generated engine tables. Original game
resources and control textures download on the device. Never commit prepared
resources, game assets, APKs, accounts or keys. See [publication](android-publication.md).

### Editing button textures

Original touch textures are downloaded at a pinned Mojang sample revision.
`tools/android_bedrock_controls.py` prepares a private development copy; its PNGs
are not source-controlled. Chat/F3/F5 use regions of `gui.png`; other states use
`ui/` and `controls/`. A resource pack can override them under
`assets/minecraft/textures/gui/bedrock/<relative path>`.

## Check

```sh
python tools/android_build.py --abi x86_64 --clippy
python -m unittest discover -s tests -p 'test_android*.py'
python tools/check_public_tree.py --history
cargo check -p horizon-android
cargo test -p horizon-client --lib --no-default-features --features android-test minecraft_import
cargo test -p horizon-client --lib --no-default-features touch
```

Use isolated AVDs and fresh game/launcher/XDG directories for runtime tests, as
required by [AGENTS.md](../AGENTS.md). Developer builds expose the optional
`tools/android_ctl.py` harness; public builds disable automatic agent control and
ignore `android-launch.json` overrides.

The API 35 x86_64 input probe verified keyboard press/release, Shift, touch,
cursor movement, both wheel axes and pointer-capture state. Five Rust tests cover
button edges, relative deltas, cancellation and repeated input snapshots. See
[the probe](../tools/android_input_probe/README.md) for reproduction and limits.
Actual USB/Bluetooth gameplay, vendor GPU compatibility and thermal performance
still need physical-device testing; emulator frame rates are not phone results.

Reviewed upstream revisions are recorded in [android-upstream.json](android-upstream.json).
Fork-specific changes and the PR #56 merge are in [the fork notes](android-fork.md);
the update procedure is in [upstream sync](android-upstream-sync.md).
