// Copyright (c) 2026 Ludovic Marie and the Horizon contributors
// SPDX-License-Identifier: MIT; see LICENSE in this directory.
// Source revision: 3304b55ef53f1d3d0c0c0118a47ef5c79093d11d. Android static-bundle adaptation.
// A click on Baritone's settings page: change the setting and keep it.
pub(super) fn run(game: &mut crate::game::Game<'_>, mod_id: &str, button: usize) {
    use crate::game::baritone as baritone;
    if mod_id != baritone::ID {
        return;
    }
    let mut settings = baritone::bot_settings(&*game);
    settings.click(button);
    baritone::set_settings(settings);
    for (key, value) in settings.stored() {
        game.native_set_setting(baritone::ID, key, &value);
    }
}
