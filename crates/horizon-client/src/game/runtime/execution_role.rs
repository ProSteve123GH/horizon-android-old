pub(super) use horizon_gameplay::execution_role::ExecutionRole;

use super::Game;
use mod_api::HostSide;

/// The hook host of `game`'s side.
pub(super) fn host_side<'a>(game: &'a mut Game<'_>) -> HostSide<'a> {
    if game.is_logical_server() {
        HostSide::Server(game)
    } else {
        HostSide::Client(game)
    }
}

impl Game<'_> {
    /// This game's side: a server simulates the world, a client does not. The
    /// one source for a helper's side; `remote` says whether a client is
    /// connected, not which side this game is.
    pub(super) fn is_logical_server(&self) -> bool {
        self.options.execution_role.is_logical_server()
    }

    /// Whether this game is a dedicated server, not the integrated server thread (which
    /// keeps `options.dedicated` set too).
    pub(super) fn is_dedicated_server(&self) -> bool {
        self.options.execution_role.is_dedicated_server()
    }
}

#[cfg(test)]
mod tests {
    use super::ExecutionRole::*;

    #[test]
    fn world_loading_keeps_in_frame_clients_and_server_roles_separate() {
        for (role, client, writes_player) in [
            (Client, true, true),
            (IntegratedServer, false, true),
            (DedicatedServer, false, false),
        ] {
            assert_eq!(role.is_client(), client);
            assert_eq!(role.writes_singleplayer_player(), writes_player);
        }
    }
    #[test]
    fn integrated_world_reopen_keeps_inventory_position_and_experience() {
        use horizon_client::save::Level;
        let root = std::env::temp_dir().join(format!("horizon-owner-save-{}", std::process::id()));
        std::fs::create_dir_all(&root).unwrap();
        let mut level = Level {
            position: Some([12.5, 80.0, -7.5]),
            xp_level: 9,
            inventory: vec![(0, "minecraft:diamond".into(), 7, 0)],
            ..Default::default()
        };
        for role in [Client, IntegratedServer, DedicatedServer] {
            let dir = root.join(format!("{role:?}"));
            if role.writes_singleplayer_player() {
                level.write(&dir).unwrap();
            } else {
                level.write_without_player(&dir).unwrap();
            }
            let read = Level::read(&dir).unwrap();
            if role.writes_singleplayer_player() {
                assert_eq!(read.position, level.position);
                assert_eq!(read.inventory, level.inventory);
                assert_eq!(read.xp_level, 9);
            } else {
                assert!(read.position.is_none());
            }
        }
        std::fs::remove_dir_all(root).unwrap();
    }
}
