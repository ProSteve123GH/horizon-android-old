fn main() {
    // Android tombstones can match a native frame to the exact private symbols.
    // This affects the final ELF only, not code generation or release optimization.
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        println!("cargo:rustc-link-arg=-Wl,--build-id=sha1");
    }
    // The cdylib compiles the shared gameplay source (`horizon-client/src/game.rs`) directly,
    // so it needs the generated module list and native mod API files that horizon-client's
    // build script writes into its own OUT_DIR.
    let dir = std::env::var("CARGO_MANIFEST_DIR").unwrap_or_default();
    let root = std::path::Path::new(&dir).join("../..");
    let out_dir = std::path::PathBuf::from(std::env::var_os("OUT_DIR").unwrap());
    println!(
        "cargo:rerun-if-changed={}",
        root.join("crates/horizon-client/src/game").display()
    );
    horizon_mod_api_gen::write_if_changed(
        out_dir.join("game_modules.rs"),
        horizon_game_discovery::declarations(
            &root.join("crates/horizon-client/src/game"),
            &[
                "native_hooks",
                "host",
                "creatures",
                // Android fork modules kept at the game root.
                "android_bundled",
                "android_input",
                "player_navigation",
                "player_navigation_cost",
                "player_navigation_goal",
                "player_navigation_glue",
                "player_navigation_tests",
                "server_mods",
                "voicechat",
            ],
        )
        .expect("discovering game modules"),
    )
    .expect("writing game modules");
    horizon_mod_api_gen::generate(&root, &out_dir, horizon_mod_api_gen::Target::Client)
        .expect("generating native mod API");
    if let Some(found) = horizon_mod_api_gen::mob_turn(&root) {
        println!("cargo:rustc-env=HORIZON_MOB_TURN={found}");
    }
}
