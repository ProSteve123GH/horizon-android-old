use std::{
    cmp::Reverse,
    collections::{BinaryHeap, HashMap},
};

pub(crate) type Node = [i32; 3];

#[derive(Clone, Copy, Default)]
pub(crate) struct Cell {
    pub solid: bool,
    pub fluid: bool,
    pub lava: bool,
}

#[derive(Debug)]
pub(crate) struct Plan {
    pub nodes: Vec<Node>,
    pub complete: bool,
}

fn walkable(query: &impl Fn(Node) -> Option<Cell>, n: Node) -> bool {
    let Some(feet) = query(n) else {
        return false;
    };
    let Some(below) = query([n[0], n[1] - 1, n[2]]) else {
        return false;
    };
    let Some(head) = query([n[0], n[1] + 1, n[2]]) else {
        return false;
    };
    (below.solid || below.fluid)
        && !feet.solid
        && !head.solid
        && !feet.lava
        && !below.lava
        && !head.lava
}

/// A cell a fall or a step up may pass through: loaded, and neither solid nor
/// lava.
fn clear(query: &impl Fn(Node) -> Option<Cell>, n: Node) -> bool {
    query(n).is_some_and(|c| !c.solid && !c.lava)
}

pub(crate) fn find_path(
    from: Node,
    goal: [f64; 3],
    near: f64,
    blocked: &[(Node, Node)],
    query: impl Fn(Node) -> Option<Cell>,
) -> Option<Plan> {
    let reached = |n: Node| {
        let c = [
            f64::from(n[0]) + 0.5,
            f64::from(n[1]),
            f64::from(n[2]) + 0.5,
        ];
        ((c[0] - goal[0]).powi(2) + (c[2] - goal[2]).powi(2)).sqrt() <= near.max(0.5)
            && (c[1] - goal[1]).abs() <= near.max(1.0) + 0.5
    };
    let h = |n: Node| {
        ((f64::from(n[0]) + 0.5 - goal[0]).abs()
            + (f64::from(n[1]) - goal[1]).abs()
            + (f64::from(n[2]) + 0.5 - goal[2]).abs())
            * 10.0
    };
    let mut open = BinaryHeap::new();
    let mut cost: HashMap<Node, u32> = HashMap::new();
    let mut came: HashMap<Node, Node> = HashMap::new();
    cost.insert(from, 0);
    open.push(Reverse((h(from) as u32, from)));
    let distance = |n: Node| {
        (f64::from(n[0]) + 0.5 - goal[0]).powi(2)
            + (f64::from(n[1]) - goal[1]).powi(2)
            + (f64::from(n[2]) + 0.5 - goal[2]).powi(2)
    };
    let mut best = from;
    let mut expanded = 0;
    while let Some(Reverse((_, n))) = open.pop() {
        if reached(n) {
            return Some(reconstruct(n, &came, true));
        }
        if distance(n) < distance(best) {
            best = n;
        }
        expanded += 1;
        if expanded >= 30_000 {
            break;
        }
        let base = cost[&n];
        for d in [[1, 0], [-1, 0], [0, 1], [0, -1]] {
            for dy in [0, 1, -1, -2, -3] {
                let m = [n[0] + d[0], n[1] + dy, n[2] + d[1]];
                // A step up needs head room above the start; a drop needs
                // the column in front clear down to the landing.
                let clearance = match dy {
                    1 => clear(&query, [n[0], n[1] + 2, n[2]]),
                    d if d < 0 => (m[1]..=n[1] + 1).all(|y| clear(&query, [m[0], y, m[2]])),
                    _ => true,
                };
                if !clearance || !walkable(&query, m) {
                    continue;
                }
                if blocked
                    .iter()
                    .any(|&(a, b)| (a == n && b == m) || (a == m && b == n))
                {
                    break;
                }
                let water = query(m).is_some_and(|b| b.fluid);
                let step = 10 + if dy != 0 { 5 } else { 0 } + if water { 30 } else { 0 };
                let c = base + step;
                if cost.get(&m).is_none_or(|&old| c < old) {
                    cost.insert(m, c);
                    came.insert(m, n);
                    open.push(Reverse((c + h(m) as u32, m)));
                }
                break;
            }
        }
    }
    (best != from && distance(best) + 1e-6 < distance(from))
        .then(|| reconstruct(best, &came, false))
}

fn reconstruct(end: Node, came: &HashMap<Node, Node>, complete: bool) -> Plan {
    let mut nodes = vec![end];
    let mut at = end;
    while let Some(&previous) = came.get(&at) {
        nodes.push(previous);
        at = previous;
    }
    nodes.reverse();
    Plan { nodes, complete }
}

/// Where a search stops (Baritone's Goal): block positions, a heuristic in
/// cost units, and the estimate when already inside the goal.
pub(crate) trait Goal: Send + Sync {
    fn is_in_goal(&self, n: Node) -> bool;
    fn heuristic(&self, n: Node) -> f64;
    /// Baritone's `Goal.heuristic()`: the estimate inside the goal.
    #[cfg_attr(not(test), allow(dead_code))]
    fn heuristic_here(&self) -> f64 {
        0.0
    }
}

/// The centre of a node, as a follower aims at it.
pub(crate) fn center(n: Node) -> [f64; 3] {
    [f64::from(n[0]) + 0.5, f64::from(n[1]), f64::from(n[2]) + 0.5]
}

/// Baritone's `AStarPathFinder`: the heuristic coefficients the best path
/// seen so far is tracked under, from the most optimistic to the least.
const COEFFICIENTS: [f64; 7] = [1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 10.0];
/// How much a new estimate must beat the best one before it replaces it.
const MIN_IMPROVEMENT: f64 = 0.01;
/// How far a partial path must get from the start to be worth following.
const MIN_DIST_PATH: f64 = 5.0;
/// Documented divergence: Baritone stops on a time limit; a phone keeps the
/// same fixed expansion budget `find_path` uses.
const MAX_EXPANSIONS: usize = 30_000;

/// One open-set entry, ordered by estimate and then node so the heap pops
/// the lowest `f` first and ties stay deterministic. `g` is the cost the entry
/// was pushed with, to tell a stale pop from a live one.
#[derive(Clone, Copy, Debug)]
struct Entry {
    f: f64,
    g: f64,
    n: Node,
}

impl PartialEq for Entry {
    fn eq(&self, o: &Self) -> bool {
        self.cmp(o) == std::cmp::Ordering::Equal
    }
}
impl Eq for Entry {}
impl PartialOrd for Entry {
    fn partial_cmp(&self, o: &Self) -> Option<std::cmp::Ordering> {
        Some(self.cmp(o))
    }
}
impl Ord for Entry {
    fn cmp(&self, o: &Self) -> std::cmp::Ordering {
        self.f.total_cmp(&o.f).then_with(|| self.n.cmp(&o.n))
    }
}

fn squared_distance(a: Node, b: Node) -> f64 {
    let dx = f64::from(a[0] - b[0]);
    let dy = f64::from(a[1] - b[1]);
    let dz = f64::from(a[2] - b[2]);
    dx * dx + dy * dy + dz * dz
}

/// Every move the clearance rules allow from `n`, pushed into `out`: each of
/// the four horizontal directions at every drop height, like Baritone's
/// `Moves` enumeration. A blocked edge skips that one move, not the
/// direction, so another height can still go through.
fn successors(
    n: Node,
    blocked: &[(Node, Node)],
    query: &impl Fn(Node) -> Option<Cell>,
    out: &mut Vec<(Node, Cell)>,
) {
    out.clear();
    for d in [[1, 0], [-1, 0], [0, 1], [0, -1]] {
        for dy in [0, 1, -1, -2, -3] {
            let m = [n[0] + d[0], n[1] + dy, n[2] + d[1]];
            // A step up needs head room above the start; a drop needs
            // the column in front clear down to the landing.
            let clearance = match dy {
                1 => clear(query, [n[0], n[1] + 2, n[2]]),
                d if d < 0 => (m[1]..=n[1] + 1).all(|y| clear(query, [m[0], y, m[2]])),
                _ => true,
            };
            if !clearance || !walkable(query, m) {
                continue;
            }
            if blocked.iter().any(|&(a, b)| (a == n && b == m) || (a == m && b == n)) {
                continue;
            }
            let Some(cell) = query(m) else {
                continue;
            };
            out.push((m, cell));
        }
    }
}

/// Baritone's A* over the same clearance rules as `find_path`
/// (`AStarPathFinder.calculate0` and `AbstractNodeCostSearch.bestSoFar`):
/// expand the lowest estimate, return the first path inside `goal`, and
/// otherwise follow the best partial path more than `MIN_DIST_PATH` away.
/// `cost` prices one step in the same units as `goal.heuristic`.
pub(crate) fn find_path_to(
    from: Node,
    goal: &dyn Goal,
    blocked: &[(Node, Node)],
    cost: impl Fn(Node, Node, Cell) -> f64,
    query: impl Fn(Node) -> Option<Cell>,
) -> Option<Plan> {
    let mut open: BinaryHeap<Reverse<Entry>> = BinaryHeap::new();
    let mut cost_so_far: HashMap<Node, f64> = HashMap::new();
    let mut came: HashMap<Node, Node> = HashMap::new();
    cost_so_far.insert(from, 0.0);
    // The best estimate seen under each coefficient, and the node it was at.
    let mut best_h = [goal.heuristic(from); 7];
    let mut best = [from; 7];
    open.push(Reverse(Entry {
        f: best_h[0],
        g: 0.0,
        n: from,
    }));
    let mut moves = Vec::new();
    let mut expanded = 0;
    while let Some(Reverse(entry)) = open.pop() {
        if goal.is_in_goal(entry.n) {
            return Some(reconstruct(entry.n, &came, true));
        }
        // A cheaper route to the node was found after this entry was pushed:
        // skip it, and do not count it against the expansion budget.
        if entry.g > cost_so_far[&entry.n] + MIN_IMPROVEMENT {
            continue;
        }
        expanded += 1;
        if expanded >= MAX_EXPANSIONS {
            break;
        }
        let base = cost_so_far[&entry.n];
        successors(entry.n, blocked, &query, &mut moves);
        for &(m, cell) in &moves {
            let step = cost(entry.n, m, cell);
            if !(step.is_finite() && step > 0.0) {
                continue;
            }
            let c = base + step;
            if cost_so_far.get(&m).is_none_or(|&old| old - c > MIN_IMPROVEMENT) {
                cost_so_far.insert(m, c);
                came.insert(m, entry.n);
                let h = goal.heuristic(m);
                open.push(Reverse(Entry { f: c + h, g: c, n: m }));
                for (i, coefficient) in COEFFICIENTS.iter().enumerate() {
                    let estimate = h + c / *coefficient;
                    if best_h[i] - estimate > MIN_IMPROVEMENT {
                        best_h[i] = estimate;
                        best[i] = m;
                    }
                }
            }
        }
    }
    for b in best {
        if squared_distance(from, b) > MIN_DIST_PATH * MIN_DIST_PATH {
            return Some(reconstruct(b, &came, false));
        }
    }
    None
}

impl Plan {
    pub(crate) fn aim(&self, p: [f64; 3], next: &mut usize, target: [f64; 3]) -> Option<[f64; 3]> {
        while *next < self.nodes.len() {
            let n = self.nodes[*next];
            let c = [
                f64::from(n[0]) + 0.5,
                f64::from(n[1]),
                f64::from(n[2]) + 0.5,
            ];
            let last = *next + 1 == self.nodes.len();
            if ((p[0] - c[0]).powi(2) + (p[2] - c[2]).powi(2)).sqrt()
                < if last { 0.3 } else { 0.45 }
                && (p[1] - c[1]).abs() < 1.1
            {
                *next += 1;
            } else {
                return Some(c);
            }
        }
        self.complete.then_some(target)
    }
}

pub(crate) fn arrived(p: [f64; 3], target: [f64; 3], near: f64) -> bool {
    ((p[0] - target[0]).powi(2) + (p[2] - target[2]).powi(2)).sqrt() <= near
        && (p[1] - target[1]).abs() <= near.max(1.0) + 1.0
}

fn horizontal_distance(p: [f64; 3], aim: [f64; 3]) -> f64 {
    ((p[0] - aim[0]).powi(2) + (p[2] - aim[2]).powi(2)).sqrt()
}

pub(crate) struct Progress {
    best_distance: f64,
}
impl Progress {
    pub(crate) fn new(position: [f64; 3], aim: [f64; 3]) -> Self {
        Self {
            best_distance: horizontal_distance(position, aim),
        }
    }
    pub(crate) fn advance(&mut self, p: [f64; 3], aim: [f64; 3]) -> bool {
        let distance = horizontal_distance(p, aim);
        if self.best_distance - distance >= 0.25 {
            self.best_distance = distance;
            true
        } else {
            false
        }
    }
    /// The closest this has come to its aim.
    pub(crate) fn best_distance(&self) -> f64 {
        self.best_distance
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[derive(Default)]
    struct Terrain {
        floors: HashMap<(i32, i32), i32>,
        cells: HashMap<Node, Cell>,
    }
    impl Terrain {
        fn flat(x: std::ops::RangeInclusive<i32>, z: std::ops::RangeInclusive<i32>) -> Self {
            let mut t = Self::default();
            for x in x {
                for z in z.clone() {
                    t.floors.insert((x, z), 63);
                }
            }
            t
        }
        fn query(&self, n: Node) -> Option<Cell> {
            let floor = self.floors.get(&(n[0], n[2]))?;
            Some(self.cells.get(&n).copied().unwrap_or(Cell {
                solid: n[1] <= *floor,
                ..Cell::default()
            }))
        }
        fn path(&self, from: Node, goal: [f64; 3], blocked: &[(Node, Node)]) -> Option<Plan> {
            find_path(from, goal, 0.6, blocked, |n| self.query(n))
        }
    }

    /// A goal at one exact node, with the straight-line estimate in cost
    /// units (admissible for the unit-cost terrain most tests use).
    struct MockGoal {
        target: Node,
    }
    impl Goal for MockGoal {
        fn is_in_goal(&self, n: Node) -> bool {
            n == self.target
        }
        fn heuristic(&self, n: Node) -> f64 {
            squared_distance(n, self.target).sqrt()
        }
    }

    fn search_to(
        t: &Terrain,
        from: Node,
        goal: &dyn Goal,
        cost: impl Fn(Node, Node, Cell) -> f64,
    ) -> Option<Plan> {
        find_path_to(from, goal, &[], cost, |n| t.query(n))
    }

    fn route(t: &Terrain, from: Node, goal: &dyn Goal) -> Option<Plan> {
        search_to(t, from, goal, |_, _, _| 1.0)
    }

    #[test]
    fn short_path_is_complete() {
        let p = Terrain::flat(0..=5, 0..=0)
            .path([0, 64, 0], [5.5, 64.0, 0.5], &[])
            .unwrap();
        assert!(p.complete);
        assert_eq!(p.nodes.last(), Some(&[5, 64, 0]));
    }

    #[test]
    fn loaded_frontier_continues_after_chunks_extend() {
        let mut t = Terrain::flat(0..=5, 0..=0);
        let goal = [10.5, 64.0, 0.5];
        let partial = t
            .path([0, 64, 0], goal, &[])
            .expect("loaded frontier should be usable");
        assert!(!partial.complete);
        assert_eq!(partial.nodes.last(), Some(&[5, 64, 0]));
        let endpoint = *partial.nodes.last().unwrap();
        assert!(
            t.path(endpoint, goal, &[]).is_none(),
            "unchanged frontier must stop"
        );
        for x in 6..=10 {
            t.floors.insert((x, 0), 63);
        }
        let complete = t.path(endpoint, goal, &[]).unwrap();
        assert!(complete.complete);
        assert_eq!(complete.nodes.last(), Some(&[10, 64, 0]));
    }

    #[test]
    fn no_closer_endpoint_fails() {
        assert!(
            Terrain::flat(-4..=0, 0..=0)
                .path([0, 64, 0], [10.5, 64.0, 0.5], &[])
                .is_none()
        );
    }

    #[test]
    fn complete_path_can_initially_move_away() {
        let mut t = Terrain::flat(-2..=0, 0..=0);
        for z in 0..=2 {
            t.floors.insert((-2, z), 63);
        }
        for x in -2..=5 {
            t.floors.insert((x, 2), 63);
        }
        for z in 0..=2 {
            t.floors.insert((5, z), 63);
        }
        let p = t.path([0, 64, 0], [5.5, 64.0, 0.5], &[]).unwrap();
        assert!(p.complete);
        assert_eq!(p.nodes[1], [-1, 64, 0]);
    }

    #[test]
    fn failed_edge_uses_bypass() {
        let blocked = [([0, 64, 0], [1, 64, 0])];
        let p = Terrain::flat(0..=3, 0..=1)
            .path([0, 64, 0], [3.5, 64.0, 0.5], &blocked)
            .unwrap();
        assert!(p.complete);
        assert!(
            !p.nodes
                .windows(2)
                .any(|w| w == [blocked[0].0, blocked[0].1])
        );
        assert_eq!(p.nodes[1], [0, 64, 1]);
    }

    #[test]
    fn failed_edge_without_bypass_stops() {
        assert!(
            Terrain::flat(0..=1, 0..=0)
                .path([0, 64, 0], [1.5, 64.0, 0.5], &[([0, 64, 0], [1, 64, 0])])
                .is_none()
        );
    }

    #[test]
    fn lava_and_unknown_terrain_are_not_walked() {
        let mut t = Terrain::flat(0..=1, 0..=0);
        t.cells.insert(
            [1, 63, 0],
            Cell {
                lava: true,
                fluid: true,
                solid: false,
            },
        );
        assert!(t.path([0, 64, 0], [1.5, 64.0, 0.5], &[]).is_none());
        t.cells.remove(&[1, 63, 0]);
        t.cells.insert(
            [1, 64, 0],
            Cell {
                lava: true,
                fluid: true,
                solid: false,
            },
        );
        assert!(t.path([0, 64, 0], [1.5, 64.0, 0.5], &[]).is_none());
        assert!(
            Terrain::flat(0..=0, 0..=0)
                .path([0, 64, 0], [5.5, 64.0, 0.5], &[])
                .is_none()
        );
    }

    #[test]
    fn one_step_up_and_three_step_drop_only_with_clearance() {
        let mut t = Terrain::flat(0..=1, 0..=0);
        t.floors.insert((1, 0), 64);
        assert!(t.path([0, 64, 0], [1.5, 65.0, 0.5], &[]).unwrap().complete);
        t.cells.insert(
            [0, 66, 0],
            Cell {
                solid: true,
                ..Cell::default()
            },
        );
        assert!(t.path([0, 64, 0], [1.5, 65.0, 0.5], &[]).is_none());
        t.cells.clear();
        t.floors.insert((1, 0), 65);
        assert!(t.path([0, 64, 0], [1.5, 66.0, 0.5], &[]).is_none());
        t.floors.insert((1, 0), 60);
        assert!(t.path([0, 64, 0], [1.5, 61.0, 0.5], &[]).unwrap().complete);
        t.cells.insert(
            [1, 64, 0],
            Cell {
                solid: true,
                ..Cell::default()
            },
        );
        assert!(t.path([0, 64, 0], [1.5, 61.0, 0.5], &[]).is_none());
        t.cells.clear();
        t.floors.insert((1, 0), 59);
        assert!(t.path([0, 64, 0], [1.5, 60.0, 0.5], &[]).is_none());
    }

    #[test]
    fn dry_bypass_costs_less_than_water() {
        let mut t = Terrain::flat(0..=2, 0..=1);
        t.cells.insert(
            [1, 64, 0],
            Cell {
                fluid: true,
                ..Cell::default()
            },
        );
        let p = t.path([0, 64, 0], [2.5, 64.0, 0.5], &[]).unwrap();
        assert!(p.complete);
        assert!(!p.nodes.contains(&[1, 64, 0]));
    }

    #[test]
    fn search_budget_returns_progress_instead_of_discarding_it() {
        let p = Terrain::flat(0..=30_010, 0..=0)
            .path([0, 64, 0], [40_000.5, 64.0, 0.5], &[])
            .unwrap();
        assert!(!p.complete);
        assert!(p.nodes.len() > 2 && p.nodes.len() <= 30_001);
    }
    #[test]
    fn consumed_partial_never_aims_at_unknown_goal_or_arrives() {
        let plan = Plan {
            nodes: vec![[0, 64, 0], [1, 64, 0]],
            complete: false,
        };
        let p = [1.5, 64.0, 0.5];
        let goal = [10.5, 64.0, 0.5];
        let mut next = 1;
        assert_eq!(plan.aim(p, &mut next, goal), None);
        assert!(!arrived(p, goal, 0.6));
    }

    #[test]
    fn replacement_path_uses_its_new_waypoint() {
        let plan = Plan {
            nodes: vec![[0, 64, 0], [0, 64, 1], [1, 64, 1]],
            complete: false,
        };
        assert_eq!(
            plan.aim([0.5, 64.0, 0.5], &mut 1, [5.5, 64.0, 0.5]),
            Some([0.5, 64.0, 1.5])
        );
        assert!(arrived([5.5, 64.0, 0.5], [5.5, 64.0, 0.5], 0.6));
    }
    #[test]
    fn jumping_in_place_does_not_reset_stuck_timer() {
        let start = [0.5, 64.0, 0.5];
        let aim = [4.5, 64.0, 0.5];
        let mut progress = Progress::new(start, aim);
        assert!(!progress.advance([0.5, 65.0, 0.5], aim));
        assert!(!progress.advance([0.6, 64.0, 0.6], aim));
        assert!(progress.advance([0.8, 64.0, 0.5], aim));
    }
    #[test]
    fn oscillation_and_vertical_drift_do_not_count_as_progress() {
        let aim = [4.5, 64.0, 0.5];
        let mut progress = Progress::new([0.5, 64.0, 0.5], aim);
        for tick in 0..400 {
            let x = if tick % 2 == 0 { 0.2 } else { 0.5 };
            assert!(
                !progress.advance([x, 64.0, 0.5], aim),
                "oscillation reset at {tick}"
            );
        }
        assert!(!progress.advance([0.5, 66.0, 0.5], aim));
    }

    #[test]
    fn only_new_best_distance_counts_and_waypoint_switch_resets_baseline() {
        let aim = [4.5, 64.0, 0.5];
        let start = [0.5, 64.0, 0.5];
        let mut progress = Progress::new(start, aim);
        assert!(!progress.advance([0.6, 64.0, 0.5], aim));
        assert!(progress.advance([0.8, 64.0, 0.5], aim));
        assert!(!progress.advance(start, aim));
        assert!(!progress.advance([0.8, 64.0, 0.5], aim));
        assert!(progress.advance([1.1, 64.0, 0.5], aim));
        let detour_aim = [1.1, 64.0, 2.5];
        let mut progress = Progress::new([1.1, 64.0, 0.5], detour_aim);
        assert!(progress.advance([1.1, 64.0, 0.8], detour_aim));
    }

    #[test]
    fn entry_orders_by_f_then_node() {
        let low = Entry {
            f: 1.0,
            g: 0.0,
            n: [0, 0, 0],
        };
        let later = Entry {
            f: 1.0,
            g: 0.0,
            n: [1, 0, 0],
        };
        let high = Entry {
            f: 2.0,
            g: 0.0,
            n: [0, 0, 0],
        };
        assert!(low < high, "lower f pops first");
        assert!(low < later, "equal f orders by node");
        let costlier = Entry {
            f: 1.0,
            g: 5.0,
            n: [0, 0, 0],
        };
        assert_eq!(low.cmp(&costlier), std::cmp::Ordering::Equal, "g is not ordered");
        let mut open = BinaryHeap::new();
        open.push(Reverse(high));
        open.push(Reverse(later));
        open.push(Reverse(low));
        assert_eq!(open.pop(), Some(Reverse(low)));
        assert_eq!(open.pop(), Some(Reverse(later)));
        assert_eq!(open.pop(), Some(Reverse(high)));
    }

    #[test]
    fn goal_at_start_is_a_single_node_plan() {
        let t = Terrain::flat(0..=5, 0..=0);
        let goal = MockGoal { target: [0, 64, 0] };
        let plan = route(&t, [0, 64, 0], &goal).unwrap();
        assert!(plan.complete);
        assert_eq!(plan.nodes, vec![[0, 64, 0]]);
    }

    #[test]
    fn reaches_an_exact_goal() {
        let t = Terrain::flat(0..=5, 0..=5);
        let goal = MockGoal { target: [5, 64, 0] };
        let plan = route(&t, [0, 64, 0], &goal).unwrap();
        assert!(plan.complete);
        assert_eq!(plan.nodes.first(), Some(&[0, 64, 0]));
        assert_eq!(plan.nodes.last(), Some(&[5, 64, 0]));
    }

    #[test]
    fn short_reachable_target_returns_none_without_a_5_block_path() {
        // A two-high wall keeps the goal three blocks away out of reach.
        let mut t = Terrain::flat(0..=3, 0..=0);
        for y in 64..=65 {
            t.cells.insert(
                [1, y, 0],
                Cell {
                    solid: true,
                    ..Cell::default()
                },
            );
        }
        let goal = MockGoal { target: [3, 64, 0] };
        assert!(route(&t, [0, 64, 0], &goal).is_none());
    }

    #[test]
    fn partial_path_is_at_least_5_blocks_from_start() {
        // The strip ends at x=29; the goal at x=100 is out of reach.
        let t = Terrain::flat(0..=29, 0..=0);
        let goal = MockGoal {
            target: [100, 64, 0],
        };
        let plan = route(&t, [0, 64, 0], &goal).unwrap();
        assert!(!plan.complete);
        let end = *plan.nodes.last().unwrap();
        assert!(
            squared_distance([0, 64, 0], end) > 25.0,
            "{end:?} is not more than 5 blocks from the start"
        );
    }

    #[test]
    fn cost_function_is_used() {
        let mut t = Terrain::flat(0..=2, 0..=1);
        t.cells.insert(
            [1, 64, 0],
            Cell {
                fluid: true,
                ..Cell::default()
            },
        );
        let goal = MockGoal { target: [2, 64, 0] };
        // Water is expensive: the route goes around it.
        let dry = search_to(&t, [0, 64, 0], &goal, |_, _, cell| {
            if cell.fluid { 30.0 } else { 1.0 }
        })
        .unwrap();
        assert!(dry.complete);
        assert!(!dry.nodes.contains(&[1, 64, 0]));
        // Water is free: the straight route through it is cheapest.
        let wet = search_to(&t, [0, 64, 0], &goal, |_, _, _| 1.0).unwrap();
        assert!(wet.complete);
        assert!(wet.nodes.contains(&[1, 64, 0]));
    }
}
