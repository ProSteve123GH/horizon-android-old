// Copyright (c) 2026 Ludovic Marie and the Horizon contributors
// SPDX-License-Identifier: MIT; see LICENSE in this directory.
// Source revision: 3304b55ef53f1d3d0c0c0118a47ef5c79093d11d. Android static-bundle adaptation.
// Baritone's row in Options > Mods, with its keys.
pub(super) fn run(mods: &mut Vec<crate::game::native_hooks::NativeMod>) {
    use crate::game::baritone as baritone;
    mods.push(crate::game::native_hooks::NativeMod {
        id: baritone::ID.into(),
        title: format!("{} {}", baritone::NAME, baritone::VERSION),
        description: baritone::DESCRIPTION.into(),
        keys: Vec::new(),
    });
}
