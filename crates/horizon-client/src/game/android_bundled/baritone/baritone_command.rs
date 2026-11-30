// Copyright (c) 2026 Ludovic Marie and the Horizon contributors
// SPDX-License-Identifier: MIT; see LICENSE in this directory.
// Source revision: 3304b55ef53f1d3d0c0c0118a47ef5c79093d11d. Android static-bundle adaptation.
// native_hooks::Game::native_command (a hook point): run `/baritone`, leave
// everything else to the game (and to other mods).
pub(super) fn run(game: &mut crate::game::Game<'_>, command: &str, ran: &mut bool) {
    if !*ran && crate::game::baritone::command(game, command) {
        *ran = true;
    }
}
