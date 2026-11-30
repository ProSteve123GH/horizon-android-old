// Copyright (c) 2026 Ludovic Marie and the Horizon contributors
// SPDX-License-Identifier: MIT; see LICENSE in this directory.
// Source revision: 3304b55ef53f1d3d0c0c0118a47ef5c79093d11d. Android static-bundle adaptation.
// Each frame: the bot walks to its goal while the mod is on.

use std::time::Duration;

pub(super) fn run(game: &mut crate::game::Game<'_>, elapsed: Duration) {
    crate::game::baritone::run(game, elapsed);
}
