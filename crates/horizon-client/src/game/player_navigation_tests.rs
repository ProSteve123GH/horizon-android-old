//! The navigator on made-up terrain: the search (from `agent_navigation`,
//! which this reuses) and the follow logic of `player_navigation.rs` decide
//! everything from `Cell`s a query gives, so no world is needed here.
use super::agent::navigation::{Cell, Goal};
use super::player_navigation::cost::WalkCosts;
use super::player_navigation::goal::{GoalBlock, GoalNear, GoalXZ, GoalYLevel};
use super::player_navigation::{
    NavOptions, NavigationResult, NavigationStatus, PlayerNavigator, PlayerView, feet_cell,
    search_cells, yaw_to,
};
use std::collections::HashMap;
use std::ops::RangeInclusive;
use std::sync::Arc;

/// Terrain of cells: a floor whose top is `floor` on every column of the
/// area (the player stands at `floor + 1`), with overrides for walls, gaps,
/// water and lava.
struct Terrain {
    x: RangeInclusive<i32>,
    z: RangeInclusive<i32>,
    floor: i32,
    cells: HashMap<[i32; 3], Cell>,
    unloaded: Vec<(i32, i32)>,
}

impl Terrain {
    fn flat(x: RangeInclusive<i32>, z: RangeInclusive<i32>, floor: i32) -> Self {
        Self {
            x,
            z,
            floor,
            cells: HashMap::new(),
            unloaded: Vec::new(),
        }
    }
    /// The cell at `n`: solid below the floor, open above it, unless
    /// overridden; `None` outside the area or on an unloaded column.
    fn cell(&self, n: [i32; 3]) -> Option<Cell> {
        let (x, z) = (n[0], n[2]);
        if !self.x.contains(&x) || !self.z.contains(&z) || self.unloaded.contains(&(x, z)) {
            return None;
        }
        Some(self.cells.get(&n).copied().unwrap_or(Cell {
            solid: n[1] <= self.floor,
            ..Cell::default()
        }))
    }
    fn set(&mut self, n: [i32; 3], cell: Cell) {
        self.cells.insert(n, cell);
    }
    fn wall(&mut self, x: i32, y: i32, z: i32) {
        self.set(
            [x, y, z],
            Cell {
                solid: true,
                ..Cell::default()
            },
        );
    }
    fn water(&mut self, x: i32, y: i32, z: i32) {
        self.set(
            [x, y, z],
            Cell {
                fluid: true,
                ..Cell::default()
            },
        );
    }
    fn lava(&mut self, x: i32, y: i32, z: i32) {
        self.set(
            [x, y, z],
            Cell {
                fluid: true,
                lava: true,
                ..Cell::default()
            },
        );
    }
    /// Every cell of the area (and a margin), as the search's query sees them.
    fn map(&self) -> HashMap<[i32; 3], Cell> {
        let mut map = HashMap::new();
        for x in self.x.start() - 2..=self.x.end() + 2 {
            for z in self.z.start() - 2..=self.z.end() + 2 {
                for y in self.floor - 6..=self.floor + 5 {
                    if let Some(c) = self.cell([x, y, z]) {
                        map.insert([x, y, z], c);
                    }
                }
            }
        }
        map
    }
    fn query(&self) -> impl FnMut([i32; 3]) -> Option<Cell> + '_ {
        move |n| self.cell(n)
    }
}

/// A route from the centre of column (0, 0) standing on `y` towards `target`.
fn route(t: &Terrain, y: i32, target: [f64; 3]) -> Option<Vec<[i32; 3]>> {
    let goal = GoalBlock {
        x: target[0].floor() as i32,
        y: target[1].round() as i32,
        z: target[2].floor() as i32,
    };
    search_cells([0, y, 0], &goal, WalkCosts::default(), &[], &t.map()).map(|p| p.nodes)
}

fn goal(x: i32, y: i32, z: i32) -> [f64; 3] {
    [f64::from(x) + 0.5, f64::from(y), f64::from(z) + 0.5]
}

const STAND: i32 = 64;

fn view(position: [f64; 3], tick: u64) -> PlayerView {
    PlayerView {
        position,
        on_ground: true,
        in_water: false,
        dead: false,
        screen: false,
        tick,
    }
}

fn navigator(t: &Terrain, target: [i32; 3], near: f64) -> PlayerNavigator {
    let goal: Arc<dyn Goal> = if near > 0.6 {
        Arc::new(GoalNear {
            x: target[0],
            y: target[1],
            z: target[2],
            range_sq: (near * near).round() as i32,
        })
    } else {
        Arc::new(GoalBlock {
            x: target[0],
            y: target[1],
            z: target[2],
        })
    };
    PlayerNavigator::new(
        [0.5, 64.0, 0.5],
        goal,
        WalkCosts::default(),
        NavOptions::new(false, false, 10_000),
        0,
        &mut t.query(),
    )
    .expect("the route exists")
}

#[test]
fn flat_route() {
    let t = Terrain::flat(0..=8, 0..=0, 63);
    let nodes = route(&t, STAND, goal(8, STAND, 0)).expect("a flat route exists");
    assert_eq!(nodes.last(), Some(&[8, STAND, 0]));
    // One block per step, each beside the last, at the same height.
    for w in nodes.windows(2) {
        let d = (w[1][0] - w[0][0]).abs() + (w[1][2] - w[0][2]).abs();
        assert_eq!(d, 1, "{:?} -> {:?}", w[0], w[1]);
        assert_eq!(w[1][1], STAND);
    }
}

#[test]
fn one_block_step_up() {
    let mut t = Terrain::flat(0..=4, 0..=0, 63);
    for x in 2..=4 {
        t.wall(x, STAND, 0);
    }
    let nodes = route(&t, STAND, goal(4, STAND + 1, 0)).expect("the step is climbable");
    assert!(nodes.contains(&[2, STAND + 1, 0]), "{nodes:?}");
    assert_eq!(nodes.last(), Some(&[4, STAND + 1, 0]));
}

#[test]
fn one_block_step_down() {
    let mut t = Terrain::flat(0..=4, 0..=0, 63);
    // The last column is one block lower: its top at 62, its 63 cell open.
    t.set(
        [4, 63, 0],
        Cell {
            solid: false,
            ..Cell::default()
        },
    );
    let nodes = route(&t, STAND, goal(4, STAND - 1, 0)).expect("the drop is walkable");
    assert_eq!(nodes.last(), Some(&[4, STAND - 1, 0]));
}

#[test]
fn two_block_wall() {
    let mut t = Terrain::flat(0..=4, 0..=0, 63);
    for y in STAND..=STAND + 1 {
        t.wall(2, y, 0);
    }
    // A two-block wall is not climbable: no route reaches the goal, and no
    // node is at or behind the wall (a partial plan may still end before it).
    let blocked = route(&t, STAND, goal(4, STAND, 0));
    assert!(
        blocked.as_ref().is_none_or(|nodes| !nodes.contains(&[4, STAND, 0])),
        "{blocked:?}"
    );
    assert!(
        blocked.as_ref().is_none_or(|nodes| nodes.iter().all(|n| n[0] < 2)),
        "{blocked:?}"
    );
    // With room beside it, the route goes around.
    let mut around = Terrain::flat(0..=4, 0..=2, 63);
    for y in STAND..=STAND + 1 {
        around.wall(2, y, 0);
    }
    let nodes = route(&around, STAND, goal(4, STAND, 0)).expect("a way around exists");
    assert!(!nodes.contains(&[2, STAND, 0]), "{nodes:?}");
    assert!(nodes.iter().any(|n| n[2] != 0));
}

#[test]
fn sneak_gap() {
    // The body is two blocks tall: a one-block gap is not walked through,
    // and a two-block passage under a ceiling is. Sneaking only changes the
    // keys held, so it never buys height.
    let mut low = Terrain::flat(0..=2, 0..=0, 63);
    low.wall(1, STAND + 1, 0);
    assert!(route(&low, STAND, goal(2, STAND, 0)).is_none());

    let mut passage = Terrain::flat(0..=2, 0..=0, 63);
    passage.wall(1, STAND + 2, 0);
    assert!(route(&passage, STAND, goal(2, STAND, 0)).is_some());

    let mut t = Terrain::flat(0..=2, 0..=0, 63);
    t.wall(1, STAND + 2, 0);
    let mut nav = PlayerNavigator::new(
        [0.5, 64.0, 0.5],
        Arc::new(GoalBlock {
            x: 2,
            y: STAND,
            z: 0,
        }),
        WalkCosts::default(),
        NavOptions::new(true, true, 10_000),
        0,
        &mut t.query(),
    )
    .expect("the route exists");
    let keys = nav.tick(view([0.5, 64.0, 0.5], 1), &mut t.query()).unwrap();
    assert!(keys.sneak);
    assert!(!keys.sprint, "sneaking drops the sprint");
}

#[test]
fn water_avoidance() {
    let mut t = Terrain::flat(0..=4, 0..=1, 63);
    // A wide pond on the straight column: the dry way around it is cheaper
    // than swimming, so the route leaves the water out.
    for x in 1..=3 {
        t.water(x, STAND, 0);
    }
    let nodes = route(&t, STAND, goal(4, STAND, 0)).expect("a dry way exists");
    for x in 1..=3 {
        assert!(!nodes.contains(&[x, STAND, 0]), "{nodes:?}");
    }
}

#[test]
fn lava_avoidance() {
    let mut t = Terrain::flat(0..=2, 0..=0, 63);
    t.lava(1, STAND, 0);
    assert!(
        route(&t, STAND, goal(2, STAND, 0)).is_none(),
        "lava is never walked"
    );
    assert!(route(&Terrain::flat(0..=2, 0..=0, 63), STAND, goal(2, STAND, 0)).is_some());
}

#[test]
fn unloaded_chunks() {
    // The search follows a partial plan only when it gets more than 5 blocks
    // from the start, so the loaded strip must be long enough for one.
    let mut t = Terrain::flat(0..=12, 0..=0, 63);
    t.unloaded.push((8, 0));
    let nodes = route(&t, STAND, goal(12, STAND, 0)).expect("the loaded part is usable");
    assert!(nodes.iter().all(|n| n[0] < 8), "{nodes:?}");
    // Nothing loaded towards the goal: no route at all.
    let mut far = Terrain::flat(0..=12, 0..=0, 63);
    for x in 1..=12 {
        far.unloaded.push((x, 0));
    }
    assert!(route(&far, STAND, goal(12, STAND, 0)).is_none());
}

#[test]
fn blocked_replan() {
    // The first route is searched, then its first step is walled off: the
    // navigator replans around it instead of ending.
    let mut t = Terrain::flat(0..=3, 0..=1, 63);
    let mut nav = navigator(&t, [3, STAND, 0], 0.6);
    let first = nav.waypoints()[1];
    t.wall(first[0], first[1], first[2]);
    t.wall(first[0], first[1] + 1, first[2]);
    for tick in 1..200 {
        let _ = nav.tick(view([0.5, 64.0, 0.5], tick), &mut t.query());
    }
    assert_ne!(nav.result(), Some(NavigationResult::Blocked));
    assert!(nav.waypoints().len() > 1);
}

#[test]
fn arrival_radius() {
    let t = Terrain::flat(0..=4, 0..=0, 63);
    // One block from the goal's centre: inside a squared radius of 2.
    let close = [1.1, 64.0, 0.5];
    let mut wide = navigator(&t, [2, STAND, 0], 1.5);
    assert!(wide.tick(view(close, 1), &mut t.query()).is_none());
    assert_eq!(
        wide.status(1),
        NavigationStatus::Done(NavigationResult::Reached)
    );
    // A tighter radius keeps going from the same spot.
    let mut tight = navigator(&t, [2, STAND, 0], 0.6);
    assert!(tight.tick(view(close, 1), &mut t.query()).is_some());
    assert_eq!(tight.result(), None);
}

#[test]
fn cancel_on_death() {
    let t = Terrain::flat(0..=4, 0..=0, 63);
    let mut nav = navigator(&t, [4, STAND, 0], 0.6);
    let dead = PlayerView {
        dead: true,
        ..view([0.5, 64.0, 0.5], 1)
    };
    assert!(nav.tick(dead, &mut t.query()).is_none());
    assert_eq!(nav.result(), Some(NavigationResult::Interrupted));
}

#[test]
fn cancel_on_menu() {
    let t = Terrain::flat(0..=4, 0..=0, 63);
    let mut nav = navigator(&t, [4, STAND, 0], 0.6);
    let menu = PlayerView {
        screen: true,
        ..view([0.5, 64.0, 0.5], 1)
    };
    assert!(nav.tick(menu, &mut t.query()).is_none());
    assert_eq!(nav.result(), Some(NavigationResult::Cancelled));
}

#[test]
fn timeout_ends_the_navigation() {
    let t = Terrain::flat(0..=8, 0..=0, 63);
    let mut nav = PlayerNavigator::new(
        [0.5, 64.0, 0.5],
        Arc::new(GoalBlock {
            x: 8,
            y: STAND,
            z: 0,
        }),
        WalkCosts::default(),
        NavOptions::new(false, false, 5),
        0,
        &mut t.query(),
    )
    .expect("the route exists");
    let here = [0.5, 64.0, 0.5];
    assert!(nav.tick(view(here, 5), &mut t.query()).is_some());
    assert!(nav.tick(view(here, 6), &mut t.query()).is_none());
    assert_eq!(nav.result(), Some(NavigationResult::TimedOut));
}

#[test]
fn pause_resume_does_not_time_out_or_replan() {
    let t = Terrain::flat(0..=8, 0..=0, 63);
    let mut nav = PlayerNavigator::new(
        [0.5, 64.0, 0.5],
        Arc::new(GoalBlock {
            x: 8,
            y: STAND,
            z: 0,
        }),
        WalkCosts::default(),
        NavOptions::new(false, false, 5),
        5,
        &mut t.query(),
    )
    .expect("the route exists");
    // Paused from tick 10 to 100: the pause does not count towards the timeout.
    nav.resume(100, 10);
    let here = [0.5, 64.0, 0.5];
    assert!(nav.tick(view(here, 100), &mut t.query()).is_some());
    assert_eq!(nav.result(), None);
    // Without the resume the same tick would have timed out.
    let mut stale = PlayerNavigator::new(
        [0.5, 64.0, 0.5],
        Arc::new(GoalBlock {
            x: 8,
            y: STAND,
            z: 0,
        }),
        WalkCosts::default(),
        NavOptions::new(false, false, 5),
        5,
        &mut t.query(),
    )
    .expect("the route exists");
    assert!(stale.tick(view(here, 100), &mut t.query()).is_none());
    assert_eq!(stale.result(), Some(NavigationResult::TimedOut));
}

#[test]
fn goal_xz_ignores_height() {
    let t = Terrain::flat(0..=4, 0..=0, 63);
    let goal = GoalXZ { x: 4, z: 0 };
    assert!(
        goal.is_in_goal([4, 12, 0]),
        "the column is the goal at any height"
    );
    assert!(!goal.is_in_goal([4, 12, 1]));
    let mut nav = PlayerNavigator::new(
        [0.5, 64.0, 0.5],
        Arc::new(goal),
        WalkCosts::default(),
        NavOptions::new(false, false, 10_000),
        0,
        &mut t.query(),
    )
    .expect("the route exists");
    // Arrival is the column, not the height the route was searched at.
    assert!(nav.tick(view([4.5, 70.0, 0.5], 1), &mut t.query()).is_none());
    assert_eq!(nav.result(), Some(NavigationResult::Reached));
}

#[test]
fn goal_y_level_reaches_the_level() {
    let mut t = Terrain::flat(0..=4, 0..=0, 63);
    // A step up from x=2 on: standing there is one block higher.
    for x in 2..=4 {
        t.wall(x, STAND, 0);
    }
    let mut nav = PlayerNavigator::new(
        [0.5, 64.0, 0.5],
        Arc::new(GoalYLevel { level: STAND + 1 }),
        WalkCosts::default(),
        NavOptions::new(false, false, 10_000),
        0,
        &mut t.query(),
    )
    .expect("the route exists");
    assert_eq!(nav.waypoints().last().map(|n| n[1]), Some(STAND + 1));
    assert!(nav.tick(view([2.5, 65.0, 0.5], 1), &mut t.query()).is_none());
    assert_eq!(nav.result(), Some(NavigationResult::Reached));
}

#[test]
fn partial_path_replans_when_the_frontier_extends() {
    let mut t = Terrain::flat(0..=12, 0..=0, 63);
    for x in 7..=12 {
        t.unloaded.push((x, 0));
    }
    let mut nav = PlayerNavigator::new(
        [0.5, 64.0, 0.5],
        Arc::new(GoalBlock {
            x: 12,
            y: STAND,
            z: 0,
        }),
        WalkCosts::default(),
        NavOptions::new(false, false, 10_000),
        0,
        &mut t.query(),
    )
    .expect("the loaded frontier is usable");
    assert!(nav.waypoints().len() > 1);
    let mut tick = 0;
    // Follow the partial plan until only its last waypoint is left.
    loop {
        tick += 1;
        let waypoint = match nav.status(tick) {
            NavigationStatus::Following { waypoint, .. } => waypoint,
            NavigationStatus::Done(result) => panic!("ended early: {result:?}"),
            NavigationStatus::Idle => panic!("idle"),
        };
        if waypoint + 1 >= nav.waypoints().len() {
            break;
        }
        let n = nav.waypoints()[waypoint];
        nav.tick(view(goal(n[0], n[1], n[2]), tick), &mut t.query());
    }
    // The chunks ahead load: stepping onto the last waypoint consumes the
    // partial plan, and the navigator replans onto the extended terrain.
    t.unloaded.clear();
    let last = *nav.waypoints().last().expect("the partial plan has nodes");
    tick += 1;
    assert!(
        nav.tick(view(goal(last[0], last[1], last[2]), tick), &mut t.query())
            .is_some()
    );
    assert_eq!(nav.result(), None);
    assert_eq!(nav.waypoints().last().copied(), Some([12, STAND, 0]));
    // The extended plan walks the rest of the way.
    for _ in 0..100 {
        tick += 1;
        let NavigationStatus::Following { waypoint, .. } = nav.status(tick) else {
            break;
        };
        let n = if waypoint < nav.waypoints().len() {
            nav.waypoints()[waypoint]
        } else {
            [12, STAND, 0]
        };
        nav.tick(view(goal(n[0], n[1], n[2]), tick), &mut t.query());
        if nav.result().is_some() {
            break;
        }
    }
    assert_eq!(nav.result(), Some(NavigationResult::Reached));
}

#[test]
fn feet_cell_floors_the_height() {
    assert_eq!(feet_cell([8.7, 64.2, -0.3]), [8, 64, -1]);
    // 64.6 + 0.1251 floors to 64, where rounding the height would give 65.
    assert_eq!(feet_cell([8.7, 64.6, -0.3]), [8, 64, -1]);
}

#[test]
fn yaw_faces_the_waypoint() {
    // Minecraft's yaw: 0 faces +Z (south), 90 faces -X (west), -90 +X (east).
    let near = |yaw: Option<f32>, want: f32| {
        let yaw = yaw.expect("a direction");
        assert!((yaw - want).abs() < 1e-4, "{yaw} != {want}");
    };
    near(yaw_to([0.0, 0.0, 0.0], [0.0, 0.0, 1.0]), 0.0);
    near(yaw_to([0.0, 0.0, 0.0], [-1.0, 0.0, 0.0]), 90.0);
    near(yaw_to([0.0, 0.0, 0.0], [1.0, 0.0, 0.0]), -90.0);
    near(yaw_to([0.0, 0.0, 0.0], [0.0, 0.0, -1.0]), 180.0);
    assert_eq!(yaw_to([1.0, 0.0, 1.0], [1.0, 0.0, 1.0]), None);
}
