// Copyright (c) 2026 Ludovic Marie and the Horizon contributors
// SPDX-License-Identifier: MIT; see LICENSE in this directory.
// Source revision: 3304b55ef53f1d3d0c0c0118a47ef5c79093d11d. Android static-bundle adaptation.
// Baritone's adapter to the game: the built-in pathfinding bot. An independent
// implementation inspired by Baritone's pathfinding concepts; no Baritone source
// is copied, and the search is Horizon's own agent pathfinder
// (`game/agent_navigation.rs`).
// Injected as `crate::game::baritone` (a native hook point): the bot's state, its
// goal, and the per-frame steering that follows that pathfinder.

use std::{cell::RefCell, time::{Duration, Instant}};

use super::{Game, Screen};
use crate::game::agent::navigation::{Plan, Progress, arrived, Node};
use horizon_client::held::Source;
use winit::keyboard::KeyCode;

pub const ID: &str = "baritone";
pub const VERSION: &str = "0.1.0";
pub const NAME: &str = "Baritone";
pub const DESCRIPTION: &str =
    "A pathfinding bot that walks to a position through the loaded terrain. Use /baritone goto, stop, status, on and off.";

/// Where the bot is: no goal, walking one, or giving up.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Status {
    #[default]
    Idle,
    Following,
    Stuck,
}

/// The walk to a position: the target's `X Y Z`, an arrival radius, a sprint
/// and a timeout.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Goal {
    pub target: [f64; 3],
    pub near: f64,
    pub sprint: bool,
    pub timeout: f64,
}

impl Goal {
    /// The goal's words: the target's `X Y Z`, then `--near R`, `--sprint`,
    /// `--timeout S`. A pure function, so the parsing is testable on its own.
    pub fn parse(words: &[&str]) -> std::result::Result<Self, String> {
        let mut pos: Vec<f64> = Vec::new();
        let mut near: Option<f64> = None;
        let mut sprint = false;
        let mut timeout: Option<f64> = None;
        let mut i = 0;
        while i < words.len() {
            let w = words[i];
            if let Some(rest) = w.strip_prefix("--") {
                if let Some((k, v)) = rest.split_once('=') {
                    let value = v
                        .parse()
                        .map_err(|_| format!("--{k} must be a number, not {v}"))?;
                    if k == "near" {
                        near = Some(value);
                    } else if k == "timeout" {
                        timeout = Some(value);
                    }
                    i += 1;
                    continue;
                }
                if rest == "sprint" {
                    sprint = true;
                    i += 1;
                    continue;
                }
                if rest == "near" || rest == "timeout" {
                    let value = words
                        .get(i + 1)
                        .ok_or_else(|| format!("--{rest} needs a value"))?;
                    let value = value
                        .parse()
                        .map_err(|_| format!("--{rest} must be a number, not {value}"))?;
                    if rest == "near" {
                        near = Some(value);
                    } else {
                        timeout = Some(value);
                    }
                    i += 2;
                    continue;
                }
            }
            let value = w.parse().map_err(|_| format!("{w} must be a number"))?;
            pos.push(value);
            i += 1;
        }
        if pos.len() < 3 {
            return Err("the goal wants X Y Z".to_owned());
        }
        Ok(Goal {
            target: [pos[0], pos[1], pos[2]],
            near: near.unwrap_or(0.6).max(0.3),
            sprint,
            timeout: timeout.unwrap_or(60.0),
        })
    }
}

/// The bot's settings, as the Mods page's buttons change them.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Settings {
    pub sprint: bool,
}

impl Settings {
    fn read(get: impl Fn(&str) -> Option<String>) -> Self {
        let flag = |key: &str| get(key).is_none_or(|v| v.trim() != "false");
        Self {
            sprint: flag("sprint"),
        }
    }
    /// The settings page's buttons, as the bot labelled them.
    pub fn labels(&self) -> Vec<String> {
        let on_off = |b: bool| if b { "ON" } else { "OFF" };
        vec![format!("Sprint: {}", on_off(self.sprint))]
    }
    /// A click on button `button` of [`Settings::labels`].
    pub fn click(&mut self, button: usize) {
        if button == 0 {
            self.sprint = !self.sprint;
        }
    }
    /// What to store, key by key.
    pub fn stored(&self) -> [(&'static str, String); 1] {
        let flag = |b: bool| if b { "true" } else { "false" };
        [("sprint", flag(self.sprint).to_owned())]
    }
}

/// The bot's state: the goal, the plan after it, and the stuck recovery.
pub(super) struct BaritoneState {
    /// `/baritone off` pauses the bot without changing Options > Mods. The mod
    /// page stays the master switch (`native_on`).
    pub enabled: bool,
    /// The goal the bot walks for: None when it is not walking.
    pub goal: Option<Goal>,
    /// The plan the bot follows, and which waypoint it steers to next.
    pub path: Option<Plan>,
    pub next: usize,
    pub blocked: Vec<(Node, Node)>,
    pub progress: Progress,
    pub progress_tick: u64,
    pub replans: u8,
    pub jump_until: u64,
    pub status: Status,
    pub started: Instant,
}

impl Default for BaritoneState {
    fn default() -> Self {
        Self {
            enabled: true,
            goal: None,
            path: None,
            next: 0,
            blocked: Vec::new(),
            progress: Progress::new([0.0; 3], [0.0; 3]),
            progress_tick: 0,
            replans: 0,
            jump_until: 0,
            status: Status::Idle,
            started: Instant::now(),
        }
    }
}

thread_local! {
    static STATE: RefCell<BaritoneState> = RefCell::new(BaritoneState::default());
    static CACHED: RefCell<Option<Settings>> = RefCell::new(None);
}

/// The bot's settings, read once through the mod's own settings keys.
pub fn bot_settings(game: &Game<'_>) -> Settings {
    CACHED.with_borrow_mut(|c| {
        *c.get_or_insert_with(|| Settings::read(|key| game.native_setting(ID, key)))
    })
}
/// Replaces the settings (the settings page changed them).
pub fn set_settings(settings: Settings) {
    CACHED.with_borrow_mut(|c| *c = Some(settings));
}

/// Whether the bot owns the movement keys this frame: a goal is set and it is
/// not stuck (a stuck bot stops and lets go).
fn steers(goal: Option<Goal>, status: Status) -> bool {
    goal.is_some() && status != Status::Stuck
}

/// Release every key the bot holds (`Source::Agent`), as a stopped bot does.
fn release_agent_keys(game: &mut Game<'_>) {
    for key in [
        KeyCode::KeyW,
        KeyCode::KeyS,
        KeyCode::KeyA,
        KeyCode::KeyD,
        KeyCode::Space,
        KeyCode::ShiftLeft,
        KeyCode::ControlLeft,
    ] {
        game.keys.release(&key, Source::Agent);
    }
}

/// Forget the goal without changing the bot's on/off flag or its settings.
fn clear_goal(state: &mut BaritoneState) {
    let enabled = state.enabled;
    *state = BaritoneState::default();
    state.enabled = enabled;
}

/// The frame the bot owns: the goal's steering, or letting go when it is off,
/// not playing, or without a goal. The movement reads the same keys and the same
/// pathfinder as the agent the player steers with.
pub fn run(game: &mut Game<'_>, elapsed: Duration) {
    let _ = elapsed;
    STATE.with_borrow_mut(|state| {
        let active = state.enabled
            && game.native_on(ID)
            && !game.settings.extras.no_ai
            && game.screen == Screen::Playing
            && game.title.is_none();
        if !active || !steers(state.goal, state.status) {
            if state.goal.is_some() {
                clear_goal(state);
                release_agent_keys(game);
            }
            return;
        }
        let Some(goal) = state.goal else {
            return;
        };
        let p = game.position();
        let on_ground = game.player.as_ref().is_some_and(|p| p.ground.on_ground);
        let horizontal = |a: [f64; 3], b: [f64; 3]| (a[0] - b[0]).hypot(a[2] - b[2]);
        if arrived(p, goal.target, goal.near) {
            state.status = Status::Idle;
            state.goal = None;
            release_agent_keys(game);
            return;
        }
        if state.started.elapsed().as_secs_f64() > goal.timeout {
            state.status = Status::Stuck;
            state.goal = None;
            release_agent_keys(game);
            return;
        }
        let previous_next = state.next;
        let mut aim = None;
        if let Some(path) = state.path.take() {
            aim = path.aim(p, &mut state.next, goal.target);
            state.path = Some(path);
        }
        if let Some(aim) = aim {
            if state.next != previous_next {
                state.progress = Progress::new(p, aim);
                state.progress_tick = game.ticks;
            } else if state.progress.advance(p, aim) {
                state.progress_tick = game.ticks;
            }
        }
        let stalled = game.ticks.saturating_sub(state.progress_tick);
        if stalled > 60 && on_ground {
            state.jump_until = game.ticks + 4;
        }
        if aim.is_none() || stalled > 120 {
            if stalled > 120 {
                state.replans += 1;
                if state.replans > 3 {
                    state.status = Status::Stuck;
                    state.goal = None;
                    release_agent_keys(game);
                    return;
                }
                let plan_len = state.path.as_ref().map_or(0, |path| path.nodes.len());
                if state.next > 0 && state.next < plan_len {
                    let edge = (
                        state
                            .path
                            .as_ref()
                            .and_then(|path| path.nodes.get(state.next - 1).copied()),
                        state
                            .path
                            .as_ref()
                            .and_then(|path| path.nodes.get(state.next).copied()),
                    );
                    if let (Some(a), Some(b)) = edge
                        && a != b
                        && !state.blocked.contains(&(a, b))
                    {
                        state.blocked.push((a, b));
                    }
                }
            }
            let from = [p[0].floor() as i32, p[1].round() as i32, p[2].floor() as i32];
            let plan = game.find_path(from, goal.target, goal.near, &state.blocked);
            let Some(plan) = plan else {
                state.status = Status::Stuck;
                state.goal = None;
                release_agent_keys(game);
                return;
            };
            let mut next = 1;
            let new_aim = plan.aim(p, &mut next, goal.target);
            state.path = Some(plan);
            state.next = next;
            state.progress_tick = game.ticks;
            state.progress = Progress::new(p, new_aim.unwrap_or(goal.target));
            aim = new_aim;
        }
        let Some(aim) = aim else {
            state.status = Status::Stuck;
            state.goal = None;
            release_agent_keys(game);
            return;
        };
        let d = [aim[0] - p[0], aim[2] - p[2]];
        if d[0].abs() + d[1].abs() > 1e-3 {
            game.yaw = (-d[0]).atan2(d[1]).to_degrees() as f32;
        }
        game.keys.press(KeyCode::KeyW, Source::Agent);
        if bot_settings(game).sprint {
            game.keys.press(KeyCode::ControlLeft, Source::Agent);
        }
        let in_water = {
            let b = p.map(|v| v.floor() as i32);
            game.res
                .facts()
                .get(game.world.block(b[0], b[1], b[2]))
                .fluid
                != horizon_client::blocks::Fluid::None
        };
        if aim[1] > p[1] + 0.5 && horizontal(p, aim) < 1.6 && on_ground {
            state.jump_until = game.ticks + 4;
        }
        if game.ticks < state.jump_until || in_water {
            game.keys.press(KeyCode::Space, Source::Agent);
        } else {
            game.keys.release(&KeyCode::Space, Source::Agent);
        }
    });
}

/// The bot walks to `goal` through the loaded terrain.
pub fn goto(game: &mut Game<'_>, goal: Goal) -> std::result::Result<String, String> {
    if !STATE.with_borrow(|s| s.enabled) {
        return Err("baritone is off; turn it on with /baritone on or in Options > Mods".to_owned());
    }
    let p = game.position();
    let from = [p[0].floor() as i32, p[1].round() as i32, p[2].floor() as i32];
    let plan = game.find_path(from, goal.target, goal.near, &[]);
    let Some(plan) = plan else {
        return Err(format!("no walking path to {goal:?} through loaded terrain"));
    };
    let mut next = 1;
    let aim = plan.aim(p, &mut next, goal.target);
    STATE.with_borrow_mut(|s| {
        s.goal = Some(goal);
        s.path = Some(plan);
        s.next = next;
        s.blocked.clear();
        s.status = Status::Following;
        s.started = Instant::now();
        s.progress = Progress::new(p, aim.unwrap_or(goal.target));
        s.progress_tick = game.ticks;
    });
    Ok(format!(
        "baritone: walking to {} {} {}",
        goal.target[0], goal.target[1], goal.target[2]
    ))
}

/// The bot stops: let go of the keys and forget the goal.
pub fn stop(game: &mut Game<'_>) {
    STATE.with_borrow_mut(clear_goal);
    release_agent_keys(game);
}

/// The bot's state, for `/baritone status`.
pub fn status(_game: &Game<'_>) -> String {
    let (status, goal, enabled) = STATE.with_borrow(|s| (s.status, s.goal, s.enabled));
    if !enabled {
        return "baritone: off (/baritone on to resume)".to_owned();
    }
    match status {
        Status::Idle => "baritone: idle (no goal set)".to_owned(),
        Status::Following => format!(
            "baritone: following to {} {} {}",
            goal.map_or(0.0, |g| g.target[0]),
            goal.map_or(0.0, |g| g.target[1]),
            goal.map_or(0.0, |g| g.target[2])
        ),
        Status::Stuck => "baritone: stuck: cannot make progress".to_owned(),
    }
}

/// `/baritone ...`, the line without its slash: `goto X Y Z`, `stop`, `status`,
/// `on`, `off`. True when the bot handled it.
pub fn command(game: &mut Game<'_>, command: &str) -> bool {
    let mut words = command.split_whitespace();
    if words.next() != Some(ID) {
        return false;
    }
    let sub = words.next().unwrap_or("");
    let args: Vec<&str> = words.collect();
    match sub {
        "goto" => {
            let Ok(goal) = Goal::parse(&args) else {
                game.native_chat(
                    "baritone: the goal wants X Y Z, --near R, --sprint and --timeout S",
                );
                return true;
            };
            match goto(game, goal) {
                Ok(text) | Err(text) => game.native_chat(&text),
            }
            true
        }
        "stop" => {
            stop(game);
            game.native_chat("baritone: stopped");
            true
        }
        "status" => {
            game.native_chat(&status(game));
            true
        }
        "on" => {
            stop(game);
            STATE.with_borrow_mut(|s| s.enabled = true);
            game.native_chat("baritone: on");
            true
        }
        "off" => {
            STATE.with_borrow_mut(|s| s.enabled = false);
            stop(game);
            game.native_chat("baritone: off");
            true
        }
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn goal_parse_reads_the_target_and_the_options() {
        let goal = Goal::parse(&["10.5", "64.0", "3.5"]).unwrap();
        assert_eq!(goal.target, [10.5, 64.0, 3.5]);
        assert_eq!(goal.near, 0.6);
        assert!(!goal.sprint);
        assert_eq!(goal.timeout, 60.0);
    }

    #[test]
    fn goal_parse_reads_the_near_and_the_sprint() {
        let goal = Goal::parse(&["0", "64", "0", "--near", "2", "--sprint", "--timeout=30"])
            .unwrap();
        assert_eq!(goal.target, [0.0, 64.0, 0.0]);
        assert_eq!(goal.near, 2.0);
        assert!(goal.sprint);
        assert_eq!(goal.timeout, 30.0);
    }

    #[test]
    fn goal_parse_clamps_a_near_below_the_minimum() {
        let goal = Goal::parse(&["1", "64", "1", "--near", "0.2"]).unwrap();
        assert_eq!(goal.near, 0.3);
    }

    #[test]
    fn a_goalless_bot_releases_the_keys() {
        assert!(!steers(None, Status::Idle));
        let goal = Goal {
            target: [1.5, 64.0, 2.5],
            near: 0.6,
            sprint: false,
            timeout: 60.0,
        };
        assert!(steers(Some(goal), Status::Following));
        assert!(!steers(Some(goal), Status::Stuck));
    }
}
