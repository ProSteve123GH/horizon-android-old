// Copyright (c) 2026 Ludovic Marie and the Horizon contributors
// SPDX-License-Identifier: MIT; see LICENSE in this directory.
// Source revision: 3304b55ef53f1d3d0c0c0118a47ef5c79093d11d. Android static-bundle adaptation.
// Baritone's settings page.
pub(super) fn run(game: &mut crate::game::Game<'_>, mod_id: &str, buttons: &mut Vec<String>) {
    use crate::game::baritone as baritone;
    if mod_id != baritone::ID {
        return;
    }
    let game = &*game;
    buttons.extend(baritone::bot_settings(game).labels());
}
