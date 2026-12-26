<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/media/readme/title-dark.png">
    <img src="docs/media/readme/title-light.png" alt="Horizon" width="320">
  </picture>
</p>

<p align="center">
  <b>Minecraft 26.4.1, rewritten from scratch in Rust.</b><br>
  Play on existing worlds and servers.
</p>

<p align="center">
  <a href="https://playhorizon.dev/download"><img src="docs/media/readme/download-button.png" alt="Download the Horizon launcher for Windows, macOS and Linux" width="400"></a><br>
  <sub>You need your own copy of Minecraft: Java Edition. Download Horizon only from playhorizon.dev or this repository's <a href="https://github.com/horizon-rust/horizon/releases">Releases</a>. Other sources are not Horizon. See <a href="docs/security.md#official-download-sources">official download sources</a>.</sub>
</p>

<p align="center">
  <a href="https://playhorizon.dev/docs/install"><b>Install guide</b></a> ·
  <a href="https://playhorizon.dev/docs/"><b>Docs</b></a> ·
  <a href="https://playhorizon.dev/mods"><b>Mods</b></a> ·
  <a href="#official-smp"><b>SMP</b></a> ·
  <a href="https://discord.gg/playhorizon"><b>Discord</b></a>
</p>

<p align="center">
  <b>Official SMP:</b> <code>play.playhorizon.dev</code><br>
  <sub>Running on Horizon's Rust server. Join with Horizon or any Minecraft: Java Edition 26.4.1 client.</sub>
</p>

<p align="center">
  <img src="docs/media/readme/hero-lookout.webp" alt="A player's view from a wooden lookout over a village: a friend in diamond armour sneaks at the edge while a creeper flashes white behind her, another friend rides a horse between the houses below, and forest, snowy peaks and the sea run to the horizon" width="100%">
</p>

<p align="center">
  <img src="docs/media/readme/signs.webp" alt="Three wooden signs: 3.5x faster start than modded Java, 38 percent more FPS than Java with Sodium, and a mod API to port your mods to Rust" width="100%">
</p>

<p align="center">
  <sub>*Against Java Edition with Sodium, Lithium, FerriteCore and ImmediatelyFast on a Ryzen 7 9800X3D with an RTX 5080. More computers on the <a href="https://playhorizon.dev/benchmarks">benchmarks page</a>.</sub>
</p>

<h2 align="center">Official SMP</h2>

<p align="center">
  Our community survival server at <code>play.playhorizon.dev</code> runs on Horizon's own Rust server.<br>
  Everyone is welcome with Horizon or any Minecraft: Java Edition 26.4.1 client, no mods required. Say hi on <a href="https://discord.gg/playhorizon">Discord</a>.
</p>

<h2 align="center">What you get</h2>

- **Vanilla Minecraft:** survival, creative and hardcore in every dimension, with the same terrain, mobs, villagers and redstone. Your saves open as they are.
- **Multiplayer:** play on vanilla and Horizon servers or over LAN, or share your world with friends by invite code. You can [host a server](https://playhorizon.dev/docs/hosting) too.
- **Mods:** Horizon's own mod system, with mods like zoom and a minimap, and shader packs. Browse the [catalogue](https://playhorizon.dev/mods) or [make a mod](https://playhorizon.dev/docs/make-a-mod).
- **Beyond vanilla:** terrain up to 1,024 chunks away, HDR, controller support, graphics presets and dynamic lights.
- **Dedicated server:** Server software for high performance, low memory usage, and near instant startup. See [the server benchmark](docs/performance/server-benchmarks.md).

<h2 align="center">What you need</h2>

- **Your own copy of Minecraft: Java Edition.** Horizon ships no Minecraft files. It builds them from the game you bought, so install version 26.4.1 and start it once.
- **Windows, macOS or Linux:** Windows on x64 or ARM64, macOS 12 or later, Linux on x86-64.

<h2 align="center">Horizon Android (this fork)</h2>

This branch is an unofficial native Android fork of Horizon, bringing the Rust game engine to Android with a native Rust/wgpu game runtime and a Jetpack Compose launcher. It supports touch-first play, single-player worlds and Java multiplayer without requiring a Java runtime on the device.

**Development status:** This fork is actively changing. Builds linked here are experimental development builds, not stable releases. Device, graphics-driver, account and server compatibility can vary.

[Get the latest dev APK](https://github.com/ProSteve123GH/horizon-android-old/releases/tag/dev-latest) ·
[Android guide](docs/android.md) ·
[Feature support](docs/android-features.md) ·
[Android documentation index](docs/README.md#android) ·
[Contributing](CONTRIBUTING_ANDROID.md) ·
[Report an issue](https://github.com/ProSteve123GH/horizon-android-old/issues)

- **Native Android game client.** Rust game runtime using wgpu, with Vulkan rendering paths and experimental OpenGL ES support.
- **Four touch-control schemes.** Joystick or D-pad movement, each with tap-to-interact or crosshair aiming. Customize button positions, sizes, opacity, handedness and layout profiles.
- **A dedicated Android launcher.** Jetpack Compose interface for installation, world and instance management, saved servers, skins, packs, shaders, mods, settings and diagnostics.
- **Minecraft installation and repair.** Download Minecraft Java directly on the device, or import an existing installation from a folder or ZIP. Downloads are verified against pinned hashes and can be reused after interruption.
- **Worlds and instances.** Manage separate instances and their worlds, settings, mods, resource packs and shader packs. Browse, rename, duplicate, launch and delete worlds.
- **Graphics and performance controls.** Rendering-mode selection, resolution scaling, frame limits, per-instance performance presets, optional display-refresh requests and Android performance hints on supported devices.
- **Input and accessibility.** Touch, physical keyboard and mouse input, configurable keypad controls, orientation options, HUD margins and gyroscope aiming where available.
- **Sound and device integration.** AAudio playback, Android vibration, screenshots with a gallery, and Android Keystore-backed storage for saved account credentials.
- **Horizon content mods.** Sandboxed `.hmod` content support on 64-bit builds. Resource packs and shader packs can also be installed through the launcher.

The fork currently targets **Minecraft: Java Edition 26.4.1**. It does not run arbitrary Minecraft JAR versions. Java mods (Fabric, Forge, NeoForge and Mixin) do not run; native-code mods are not built for Android; hardware gamepad support is incomplete; Microsoft account integration is still a development configuration. A successful CI build is not a device test. See [Android feature support](docs/android-features.md) for the detailed implementation and remaining platform work, and [Development APKs](docs/android-dev-builds.md) before installing or distributing these builds.

The Android build uses the Rust toolchain pinned in `rust-toolchain.toml`, Python 3.11+, Android SDK platform 36, Android build tools 35, NDK 28.2.13676358, JDK 17 for Gradle and Gradle 8.14. See the [Android build guide](docs/android.md#build-developers-only) for full setup, signing, output paths and checks. Keep generated inputs, Minecraft files, APKs, account data and signing keys out of Git.

**Horizon Android is not an official Minecraft product and is not approved by or associated with Mojang or Microsoft.** Minecraft is a trademark of Mojang Synergies AB.

<h2 align="center">Made by the Horizon Team</h2>

<table align="center">
  <tr>
    <td align="center" width="140"><a href="https://github.com/kacpherek"><img src="https://github.com/kacpherek.png?size=160" width="80" alt="Kacper"><br><b>Kacper</b></a></td>
    <td align="center" width="140"><a href="https://github.com/Online5277"><img src="https://github.com/Online5277.png?size=160" width="80" alt="Cosmic"><br><b>Cosmic</b></a></td>
    <td align="center" width="140"><a href="https://github.com/levzzz5154"><img src="https://github.com/levzzz5154.png?size=160" width="80" alt="levzzz"><br><b>levzzz</b></a></td>
    <td align="center" width="140"><a href="https://github.com/rdbtCVS"><img src="https://github.com/rdbtCVS.png?size=160" width="80" alt="rdbt"><br><b>rdbt</b></a></td>
    <td align="center" width="140"><a href="https://github.com/dezer-x"><img src="https://github.com/dezer-x.png?size=160" width="80" alt="Anthony S"><br><b>Anthony S</b></a></td>
    <td align="center" width="140"><a href="https://github.com/NikitaMGrimm"><img src="https://github.com/NikitaMGrimm.png?size=160" width="80" alt="Nikita"><br><b>Nikita</b></a></td>
    <td align="center" width="140"><a href="https://github.com/ludovic111"><img src="https://github.com/ludovic111.png?size=160" width="80" alt="Ludovic Marie"><br><b>Ludovic Marie</b></a><br><sub>Founder</sub></td>
  </tr>
</table>

<p align="center">
  <sub>and everyone who has contributed</sub><br><br>
  <a href="https://github.com/horizon-rust/horizon/graphs/contributors">Everyone who has contributed to Horizon</a>
</p>

<p align="center">
  <sub>Sponsored by</sub><br><br>
  <a href="https://blacksmith.sh"><img src="docs/media/readme/blacksmith.png" alt="CI powered by Blacksmith" width="280" align="middle"></a>
  &nbsp;&nbsp;&nbsp;&nbsp;
  <a href="https://coderabbit.link/horizon">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/media/readme/coderabbit-dark.png">
      <source media="(prefers-color-scheme: light)" srcset="docs/media/readme/coderabbit-light.png">
      <img src="docs/media/readme/coderabbit-light.png" alt="Code reviews by CodeRabbit" width="260" align="middle">
    </picture>
  </a>
</p>

<p align="center">
  <a href="docs/native-client.md#run-from-a-checkout"><b>Build guide</b></a> ·
  <a href="docs/README.md"><b>Developer docs</b></a> ·
  <a href="CONTRIBUTING.md"><b>Contributing</b></a> ·
  <a href="GOVERNANCE.md"><b>Governance</b></a> ·
  <a href="https://opencollective.com/horizonrust"><b>Sponsor</b></a>
</p>

<sub>Horizon is released under the [GNU LGPL, version 3 or later](LICENSE), for the project's original work. Code merged before the move from MIT stays available under the [MIT licence](LICENSES/MIT.txt). Dependencies keep their own licences, see the [notices](THIRD_PARTY_NOTICES.md). Founded by [Ludovic Marie](https://lu4ovic.com) and built by the Horizon Team and [its contributors](https://github.com/horizon-rust/horizon/graphs/contributors) (GitLab period: [credits](docs/gitlab-period-credits.md)). You can support it on [Open Collective](https://opencollective.com/horizonrust) (fiscally hosted by [Open Source Collective](https://opencollective.com/opensource)), where every income and expense is public.</sub>

<sub>NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT. Minecraft is a trademark of Mojang Synergies AB; its code and assets belong to Mojang and Microsoft under the [Minecraft EULA](https://www.minecraft.net/en-us/eula).</sub>
