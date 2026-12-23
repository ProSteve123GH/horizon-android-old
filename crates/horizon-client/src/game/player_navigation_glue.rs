//! The navigator bound to the game: the fields `Game` keeps, the tick that
//! follows its route with the player's keys, and the commands in
//! `commands/navigation.rs`. The search and follow logic itself is
//! `player_navigation.rs`, testable without a world.
use super::{
    Game,
    agent::navigation::Goal,
    commands::CommandError,
    player_navigation::{
        self as nav, NavKeys, NavOptions, NavigationResult, NavigationStatus, PlayerNavigator,
        PlayerView, cost::WalkCosts, goal::StoredGoal,
    },
};
use horizon_client::text::Text;
use std::sync::Arc;
use winit::keyboard::KeyCode;

/// The keys the navigator presses (all released when it ends).
const NAV_KEYS: [KeyCode; 4] = [
    KeyCode::KeyW,
    KeyCode::Space,
    KeyCode::ShiftLeft,
    KeyCode::ControlLeft,
];

fn failure(key: &str) -> CommandError {
    CommandError::new(Text::translate(key, &[]))
}

impl Game<'_> {
    /// The player `/goto` can move: this window's own. A guest's body is
    /// driven by its client's input, not by this game's keys.
    pub(super) fn navigation_player(&self) -> Result<(), CommandError> {
        if self.lan_acting.is_some() {
            return Err(failure("horizon.command.goto.own_player_only"));
        }
        if self.player.is_none() {
            return Err(failure("horizon.command.goto.no_player"));
        }
        Ok(())
    }

    /// Starts following a route to `goal`; a running navigation is replaced.
    pub(super) fn start_navigation(
        &mut self,
        goal: Arc<dyn Goal>,
        options: NavOptions,
    ) -> Result<(), CommandError> {
        self.navigation_player()?;
        self.end_navigation(None);
        self.navigation_paused = None;
        let p = self.player.as_ref().expect("checked").position;
        let from = [p.x, p.y, p.z];
        let facts = self.res.facts();
        let world = &self.world;
        let mut query = nav::player_cell_query(
            |cx, cz| world.chunks.contains_key(&(cx, cz)),
            |n| {
                let state = world.block(n[0], n[1], n[2]);
                nav::cell_of(facts, state)
            },
        );
        let costs = WalkCosts {
            sprint: options.sprint,
            sneak: options.sneak,
        };
        let navigator = PlayerNavigator::new(from, goal, costs, options, self.ticks, &mut query)
            .map_err(|_| failure("horizon.command.goto.no_path"))?;
        self.player_navigator = Some(navigator);
        self.navigation_dimension = Some(self.dim);
        Ok(())
    }

    /// Stores `goal` for `/path` and starts towards it (`/goto`). The goal
    /// stays stored when the start fails, as Baritone's `setGoalAndPath` does.
    pub(super) fn set_goal_and_path(
        &mut self,
        goal: StoredGoal,
        options: NavOptions,
    ) -> Result<(), CommandError> {
        self.navigation_goal = Some(goal);
        let resolved = self
            .navigation_goal
            .as_ref()
            .map(StoredGoal::resolve)
            .expect("just set");
        self.start_navigation(resolved, options)
    }

    /// Starts towards the goal `/goal` stored.
    pub(super) fn path_to_stored_goal(&mut self, options: NavOptions) -> Result<(), CommandError> {
        let resolved = self
            .navigation_goal
            .as_ref()
            .map(StoredGoal::resolve)
            .ok_or_else(|| failure("horizon.command.goal.missing"))?;
        self.start_navigation(resolved, options)
    }

    /// Holds the navigator where it is: its keys are released and the timeout
    /// does not run until `/resume`.
    pub(super) fn pause_navigation(&mut self) -> Result<(), CommandError> {
        if self.player_navigator.is_none() {
            return Err(failure("horizon.command.pause.nothing"));
        }
        if self.navigation_paused.is_some() {
            return Err(failure("horizon.command.pause.already"));
        }
        // A chat pause already running folds into the manual one: its time is
        // credited once, whenever the navigation resumes.
        let since = self.navigation_chat_pause.take().unwrap_or(self.ticks);
        self.navigation_paused = Some(since);
        for key in NAV_KEYS {
            self.keys.release(&key, horizon_client::held::Source::Navigator);
        }
        Ok(())
    }

    /// Continues a paused navigator, its clocks shifted by the pause.
    pub(super) fn resume_navigation(&mut self) -> Result<(), CommandError> {
        let Some(paused_since) = self.navigation_paused else {
            return Err(failure("horizon.command.resume.not_paused"));
        };
        // A chat pause folded into the manual one: the earliest of the two is
        // where the navigation really stopped.
        let since = self
            .navigation_chat_pause
            .take()
            .map_or(paused_since, |chat| chat.min(paused_since));
        if let Some(nav) = self.player_navigator.as_mut() {
            nav.resume(self.ticks, since);
            self.navigation_paused = None;
            return Ok(());
        }
        self.navigation_paused = None;
        Err(failure("horizon.command.pause.nothing"))
    }

    pub(super) fn navigation_is_paused(&self) -> bool {
        self.navigation_paused.is_some()
    }

    /// One tick of the running navigation, after `advance_agent`: turns the
    /// view at the next waypoint and presses the keys it asks for. A dead
    /// player, an open screen, a closed world or another dimension ends it;
    /// the chat only pauses it, since typing there takes the movement keys
    /// anyway.
    pub(super) fn advance_player_navigation(&mut self) {
        if self.player_navigator.is_none() {
            return;
        }
        // A route is searched in one dimension: another one ends it.
        if self.navigation_dimension != Some(self.dim) {
            self.end_navigation(Some(NavigationResult::Interrupted));
            return;
        }
        // Typing in the chat takes the movement keys: let go and hold the
        // timeout and stall clocks until it closes.
        if self.screen == super::Screen::Chat {
            if self.navigation_chat_pause.is_none() {
                self.navigation_chat_pause = Some(self.ticks);
                for key in NAV_KEYS {
                    self.keys.release(&key, horizon_client::held::Source::Navigator);
                }
            }
            return;
        }
        // The chat time does not count against the navigation, unless a
        // manual `/pause` holds it.
        if let Some(since) = self.navigation_chat_pause.take()
            && self.navigation_paused.is_none()
            && let Some(nav) = self.player_navigator.as_mut()
        {
            nav.resume(self.ticks, since);
        }
        if self.navigation_paused.is_some() {
            return;
        }
        let Some(p) = self.player.as_ref().map(|p| p.position) else {
            self.end_navigation(Some(NavigationResult::Interrupted));
            return;
        };
        let position = [p.x, p.y, p.z];
        let view = PlayerView {
            position,
            on_ground: self.player.as_ref().is_some_and(|p| p.ground.on_ground),
            // Feet in a fluid (or swimming): the navigator holds jump.
            in_water: self.player.as_ref().is_some_and(|p| {
                p.swimming || {
                    let b = [
                        p.position.x.floor() as i32,
                        p.position.y.floor() as i32,
                        p.position.z.floor() as i32,
                    ];
                    let facts = self.res.facts();
                    facts.get(self.world.block(b[0], b[1], b[2])).fluid
                        != horizon_client::blocks::Fluid::None
                }
            }),
            dead: self.screen == super::Screen::Dead,
            screen: self.screen != super::Screen::Playing,
            tick: self.ticks,
        };
        let facts = self.res.facts();
        let world = &self.world;
        let mut query = nav::player_cell_query(
            |cx, cz| world.chunks.contains_key(&(cx, cz)),
            |n| {
                let state = world.block(n[0], n[1], n[2]);
                nav::cell_of(facts, state)
            },
        );
        let keys = self
            .player_navigator
            .as_mut()
            .and_then(|n| n.tick(view, &mut query));
        // The keys are owned: release the query's borrows of `res` and `world`
        // before the navigator is mutated below.
        drop(query);
        let Some(keys) = keys else {
            let result = self.player_navigator.as_ref().and_then(|n| n.result());
            self.end_navigation(result);
            return;
        };
        // The view turns at the waypoint first: the keys move relative to it.
        if let Some(yaw) = self.navigation_yaw(position) {
            self.yaw = yaw;
        }
        self.apply_navigation_keys(keys);
    }

    /// The yaw towards the waypoint the navigator aims at now.
    fn navigation_yaw(&self, position: [f64; 3]) -> Option<f32> {
        let aim = match self.player_navigator.as_ref()?.status(self.ticks) {
            NavigationStatus::Following { aim, .. } => aim,
            _ => return None,
        };
        nav::yaw_to(position, aim)
    }

    fn apply_navigation_keys(&mut self, keys: NavKeys) {
        for (key, down) in [
            (KeyCode::KeyW, keys.forward),
            (KeyCode::Space, keys.jump),
            (KeyCode::ShiftLeft, keys.sneak),
            (KeyCode::ControlLeft, keys.sprint),
        ] {
            if down {
                self.keys.press(key, horizon_client::held::Source::Navigator);
            } else {
                self.keys.release(&key, horizon_client::held::Source::Navigator);
            }
        }
    }

    /// Releases the navigator's keys and drops it, telling the player how it
    /// ended when `result` names it.
    pub(super) fn end_navigation(&mut self, result: Option<NavigationResult>) {
        for key in NAV_KEYS {
            self.keys.release(&key, horizon_client::held::Source::Navigator);
        }
        self.player_navigator = None;
        self.navigation_paused = None;
        self.navigation_chat_pause = None;
        self.navigation_dimension = None;
        if let Some(result) = result {
            let key = match result {
                NavigationResult::Reached => "horizon.command.goto.reached",
                NavigationResult::TimedOut => "horizon.command.goto.timed_out",
                NavigationResult::Blocked => "horizon.command.goto.blocked",
                NavigationResult::Cancelled => "horizon.command.stop.stopped",
                NavigationResult::Interrupted => "horizon.command.goto.interrupted",
            };
            self.feedback(Text::translate(key, &[]));
        }
    }

    /// Whether `command` (without its slash) is one the local navigator runs
    /// instead of the server: its own names always, and Baritone's short
    /// aliases unless the chat's tree (the server's or a mod's) has the same
    /// literal and the player may run it. A client mod's command is never
    /// shadowed.
    pub(super) fn local_navigation_command(&mut self, command: &str) -> bool {
        let name = command.split(' ').next().unwrap_or("");
        let local = match name {
            "goto" | "goal" | "path" | "pause" | "resume" | "paused" | "invert" | "thisway"
            | "surface" => true,
            "stop" | "c" | "cancel" | "p" | "paws" | "r" | "unpause" | "unpaws" | "forward"
            | "top" => {
                // A server command the player cannot run leaves the name to
                // the local navigator.
                let tree = super::chat::chat_tree(&self.remote, &self.mods);
                tree.find(name).is_none_or(|node| {
                    tree.nodes[node].permission > self.ui.registries.permission
                })
            }
            _ => return false,
        };
        if !local || self.client_mod_owns(name) {
            return false;
        }
        let mut d = horizon_client::command::Dispatcher::new();
        Self::register_navigation(&mut d, 0);
        let parse = d.parse(command, &self.ui.registries);
        match parse.executable() {
            Ok((ctx, _)) => {
                let ctx = ctx.clone();
                let root = parse.context.clone();
                self.exec = Default::default();
                if let Err(e) = self.run_chain(&root, &ctx) {
                    if e.input.is_some() {
                        self.syntax_failure(&e, command);
                    } else {
                        self.command_failure(e.message);
                    }
                }
            }
            Err(e) => self.syntax_failure(&e, command),
        }
        true
    }

    /// Whether a client mod owns `name`, without running it: the condition
    /// `client_mod_command` (game/native_hooks.rs) runs a command on.
    fn client_mod_owns(&mut self, name: &str) -> bool {
        if self.lan_acting.is_some() {
            return false;
        }
        let mut names = Vec::new();
        self.native_commands(&mut names);
        if names.iter().any(|n| *n == name) {
            return true;
        }
        #[cfg(feature = "mods")]
        {
            if self.mods.mods.has_command(name) {
                return true;
            }
        }
        false
    }
}
