//! The player navigator: what `/goto` walks with. A `Goal` says where to stop,
//! `search` finds a walking route through the loaded terrain (the agent's A*,
//! `agent_navigation::find_path_to`), and `PlayerNavigator` follows the route
//! tick by tick, pressing the same keys a player would. Every decision is a
//! plain function over `Cell`s a query gives, so the tests in
//! `player_navigation_tests.rs` run it on made-up terrain with no world.
#[path = "player_navigation_goal.rs"]
pub(crate) mod goal;
#[path = "player_navigation_cost.rs"]
pub(crate) mod cost;

// `cost` reads cells through `super::agent::navigation`: keep that path.
use super::agent;
use super::agent::navigation::{self as agent_navigation, Cell, Goal, Node, Plan, Progress};
use cost::WalkCosts;
use std::sync::Arc;

/// What a route is searched through: the cell at `n`, `None` where the world
/// is unloaded (`player_cell_query` reads a game's).
pub(crate) type CellQuery<'a> = dyn FnMut(Node) -> Option<Cell> + 'a;

/// The player's options for one navigation.
#[derive(Clone, Copy, Debug, PartialEq)]
pub(crate) struct NavOptions {
    pub sprint: bool,
    pub sneak: bool,
    pub timeout_tick: u64,
}

impl NavOptions {
    pub(crate) fn new(sprint: bool, sneak: bool, timeout_tick: u64) -> Self {
        Self {
            sprint,
            sneak,
            timeout_tick,
        }
    }
}

impl Default for NavOptions {
    fn default() -> Self {
        Self {
            sprint: false,
            sneak: false,
            timeout_tick: 1200,
        }
    }
}

/// How a navigation ended.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum NavigationResult {
    Reached,
    TimedOut,
    Blocked,
    Cancelled,
    Interrupted,
}

/// What the navigator is doing now.
#[derive(Clone, Debug, PartialEq)]
pub(crate) enum NavigationStatus {
    #[allow(dead_code)]
    Idle,
    Following {
        aim: [f64; 3],
        waypoint: usize,
        waypoints: usize,
        distance: f64,
    },
    Done(NavigationResult),
}

/// The keys one tick of following asks for.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(crate) struct NavKeys {
    pub forward: bool,
    pub jump: bool,
    pub sneak: bool,
    pub sprint: bool,
}

/// What the navigator sees of the player, the world and the tick each tick.
#[derive(Clone, Copy, Debug)]
pub(crate) struct PlayerView {
    pub position: [f64; 3],
    pub on_ground: bool,
    pub in_water: bool,
    pub dead: bool,
    pub screen: bool,
    pub tick: u64,
}

/// One navigation: its goal, its options, its route and how far it got.
pub(crate) struct PlayerNavigator {
    goal: Arc<dyn Goal>,
    costs: WalkCosts,
    options: NavOptions,
    path: Plan,
    blocked: Vec<(Node, Node)>,
    progress: Progress,
    next: usize,
    /// Tick of the last waypoint progress, and the tick it started.
    progress_tick: u64,
    started_tick: u64,
    replans: u32,
    jump_until: u64,
    /// Where the navigator last aimed, for `status`.
    aim: [f64; 3],
    result: Option<NavigationResult>,
}

impl PlayerNavigator {
    /// The most replans before the route counts as blocked.
    const MAX_REPLANS: u32 = 3;
    /// Ticks without progress before a replan.
    const STALL_TICKS: u64 = 120;
    /// Ticks without progress (on the ground) before a jump is tried.
    const JUMP_AFTER: u64 = 60;

    /// A navigation from `from` towards `goal`, its first route searched now.
    /// `Err` when no route leads anywhere closer through the loaded terrain.
    pub(crate) fn new(
        from: [f64; 3],
        goal: Arc<dyn Goal>,
        costs: WalkCosts,
        options: NavOptions,
        tick: u64,
        query: &mut CellQuery<'_>,
    ) -> Result<Self, NavigationResult> {
        let start = feet_cell(from);
        let path = search(start, &*goal, costs, &[], query).ok_or(NavigationResult::Blocked)?;
        let target = path
            .nodes
            .last()
            .copied()
            .map(agent_navigation::center)
            .unwrap_or(from);
        let mut next = 1;
        let aim_now = path.aim(from, &mut next, target).unwrap_or(target);
        Ok(Self {
            goal,
            costs,
            options,
            path,
            blocked: Vec::new(),
            progress: Progress::new(from, aim_now),
            next,
            progress_tick: tick,
            started_tick: tick,
            replans: 0,
            jump_until: 0,
            aim: aim_now,
            result: None,
        })
    }

    /// After a pause: the stall clock and the timeout restart from `now`.
    pub(crate) fn resume(&mut self, now: u64, paused_since: u64) {
        let paused = now.saturating_sub(paused_since);
        self.started_tick = self.started_tick.saturating_add(paused);
        self.progress_tick = now;
        self.jump_until = 0;
    }

    /// The route searched so far, for tests and status.
    #[cfg_attr(not(test), allow(dead_code))]
    pub(crate) fn waypoints(&self) -> &[Node] {
        &self.path.nodes
    }
    #[cfg_attr(not(test), allow(dead_code))]
    pub(crate) fn result(&self) -> Option<NavigationResult> {
        self.result
    }
    /// Ends the navigation with `why`, if it is not over yet.
    pub(crate) fn cancel(&mut self, why: NavigationResult) {
        if self.result.is_none() {
            self.result = Some(why);
        }
    }
    pub(crate) fn status(&self, _tick: u64) -> NavigationStatus {
        if let Some(result) = self.result {
            return NavigationStatus::Done(result);
        }
        let here = self.progress.best_distance();
        NavigationStatus::Following {
            aim: self.aim,
            waypoint: self.next,
            waypoints: self.path.nodes.len(),
            distance: here,
        }
    }

    /// One tick: where the player is now, and the keys to press. `None` once
    /// the navigation is over (its `result` says how).
    pub(crate) fn tick(&mut self, view: PlayerView, query: &mut CellQuery<'_>) -> Option<NavKeys> {
        if self.result.is_some() {
            return None;
        }
        if view.dead || view.screen {
            self.cancel(if view.dead {
                NavigationResult::Interrupted
            } else {
                NavigationResult::Cancelled
            });
            return None;
        }
        let p = view.position;
        // Arrival wins over the timeout on the tick that both happen.
        if self.goal.is_in_goal(feet_cell(p)) {
            self.cancel(NavigationResult::Reached);
            return None;
        }
        if view.tick.saturating_sub(self.started_tick) > self.options.timeout_tick {
            self.cancel(NavigationResult::TimedOut);
            return None;
        }
        let target = self
            .path
            .nodes
            .last()
            .copied()
            .map(agent_navigation::center)
            .unwrap_or(p);
        let previous_next = self.next;
        let mut aim = self.path.aim(p, &mut self.next, target);
        if let Some(aim_now) = aim {
            if self.next != previous_next {
                self.progress = Progress::new(p, aim_now);
                self.progress_tick = view.tick;
                // Only consecutive stalls count towards giving up.
                self.replans = 0;
            } else if self.progress.advance(p, aim_now) {
                self.progress_tick = view.tick;
            }
            self.aim = aim_now;
        }
        let stalled = view.tick.saturating_sub(self.progress_tick);
        if stalled > Self::JUMP_AFTER && view.on_ground {
            self.jump_until = view.tick + 4;
        }
        if aim.is_none() || stalled > Self::STALL_TICKS {
            if stalled > Self::STALL_TICKS {
                self.replans += 1;
                if self.replans > Self::MAX_REPLANS {
                    self.cancel(NavigationResult::Blocked);
                    return None;
                }
                if self.next > 0 && self.next < self.path.nodes.len() {
                    let edge = (self.path.nodes[self.next - 1], self.path.nodes[self.next]);
                    if edge.0 != edge.1 && !self.blocked.contains(&edge) {
                        self.blocked.push(edge);
                    }
                }
            }
            let Some(path) = search(
                feet_cell(p),
                &*self.goal,
                self.costs,
                &self.blocked,
                query,
            ) else {
                self.cancel(NavigationResult::Blocked);
                return None;
            };
            self.path = path;
            self.next = 1;
            self.progress_tick = view.tick;
            // The replacement path has its own end: never aim at the old one's.
            let target = self
                .path
                .nodes
                .last()
                .copied()
                .map(agent_navigation::center)
                .unwrap_or(p);
            aim = self.path.aim(p, &mut self.next, target);
            let aim_now = aim.unwrap_or(target);
            self.progress = Progress::new(p, aim_now);
            self.aim = aim_now;
        }
        let Some(aim) = aim else {
            self.cancel(NavigationResult::Blocked);
            return None;
        };
        let mut keys = NavKeys {
            forward: true,
            sneak: self.options.sneak,
            sprint: self.options.sprint && !self.options.sneak,
            ..NavKeys::default()
        };
        // Step up onto the next block, or swim out of water.
        let horizontal = ((aim[0] - p[0]).powi(2) + (aim[2] - p[2]).powi(2)).sqrt();
        if aim[1] > p[1] + 0.5 && horizontal < 1.6 && view.on_ground {
            self.jump_until = view.tick + 4;
        }
        keys.jump = view.tick < self.jump_until || view.in_water;
        Some(keys)
    }
}

/// The yaw that faces `aim` from `p`, in degrees (vanilla's: 0 faces +Z).
pub(crate) fn yaw_to(p: [f64; 3], aim: [f64; 3]) -> Option<f32> {
    let d = [aim[0] - p[0], aim[2] - p[2]];
    if d[0].abs() + d[1].abs() < 1e-3 {
        return None;
    }
    Some((-d[0]).atan2(d[1]).to_degrees() as f32)
}

/// The feet cell a position names (Baritone's `playerFeet`): floor(y + 0.1251).
pub(crate) fn feet_cell(p: [f64; 3]) -> Node {
    [
        p[0].floor() as i32,
        (p[1] + 0.1251).floor() as i32,
        p[2].floor() as i32,
    ]
}

/// A route from `from` to `goal`, through the loaded terrain `query` knows
/// and priced by `costs`. `None` when nothing closer is reachable.
pub(crate) fn search(
    from: Node,
    goal: &dyn Goal,
    costs: WalkCosts,
    blocked: &[(Node, Node)],
    query: &mut CellQuery<'_>,
) -> Option<Plan> {
    // The search asks only (a `Fn`), reading through one lookup per cell.
    let lookup = std::cell::RefCell::new(query);
    agent_navigation::find_path_to(
        from,
        goal,
        blocked,
        |a, b, cell| costs.step(a, b, cell),
        |n| (&mut *lookup.borrow_mut())(n),
    )
}

/// Reads the world's blocks as `Cell`s for the navigator: `None` for a chunk
/// that is not loaded, so a route never leaves what the player can see.
pub(crate) fn player_cell_query<'a>(
    loaded: impl Fn(i32, i32) -> bool + 'a,
    cell: impl Fn([i32; 3]) -> Cell + 'a,
) -> impl FnMut(Node) -> Option<Cell> + 'a {
    move |n| {
        if !loaded(n[0] >> 4, n[2] >> 4) {
            return None;
        }
        Some(cell(n))
    }
}

/// The cell facts of one block state, as the agent's search reads them.
pub(crate) fn cell_of(
    facts: &horizon_client::blocks::BlockFacts,
    state: horizon_world::registry::BlockStateId,
) -> Cell {
    let f = facts.get(state);
    Cell {
        solid: f.full_collision || f.legacy_solid,
        fluid: f.fluid != horizon_client::blocks::Fluid::None,
        lava: &*f.name == "minecraft:lava",
    }
}

/// A route re-read from a map of cells, for tests: the terrain as cells.
#[cfg(test)]
pub(crate) fn search_cells(
    from: Node,
    goal: &dyn Goal,
    costs: WalkCosts,
    blocked: &[(Node, Node)],
    cells: &std::collections::HashMap<Node, Cell>,
) -> Option<Plan> {
    agent_navigation::find_path_to(
        from,
        goal,
        blocked,
        |a, b, cell| costs.step(a, b, cell),
        |n| cells.get(&n).copied(),
    )
}
