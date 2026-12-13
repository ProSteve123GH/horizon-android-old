//! Baritone's goals: where a navigation stops and how far it thinks it is
//! (api/pathing/goals). Block positions, as the search works on them.
use super::super::agent::navigation::{Goal, Node};
use super::cost;
use std::sync::Arc;

const SQRT_2: f64 = std::f64::consts::SQRT_2;
/// Baritone's `costHeuristic` setting: its default is 3.563.
const COST_HEURISTIC: f64 = 3.563;

/// A specific block.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) struct GoalBlock {
    pub(crate) x: i32,
    pub(crate) y: i32,
    pub(crate) z: i32,
}

/// A horizontal position at any height (long-range goals).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) struct GoalXZ {
    pub(crate) x: i32,
    pub(crate) z: i32,
}

/// One Y level (mining to a depth).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) struct GoalYLevel {
    pub(crate) level: i32,
}

/// Within `range_sq` (squared distance) of a block.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) struct GoalNear {
    pub(crate) x: i32,
    pub(crate) y: i32,
    pub(crate) z: i32,
    pub(crate) range_sq: i32,
}

/// The block, or the one below it: satisfied by standing at either.
#[cfg_attr(not(test), allow(dead_code))]
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) struct GoalTwoBlocks {
    pub(crate) x: i32,
    pub(crate) y: i32,
    pub(crate) z: i32,
}

/// Next to the block, not inside it (a chest).
#[cfg_attr(not(test), allow(dead_code))]
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) struct GoalGetToBlock {
    pub(crate) x: i32,
    pub(crate) y: i32,
    pub(crate) z: i32,
}

/// The x or z axis at a height: the arms of a cross.
#[cfg_attr(not(test), allow(dead_code))]
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) struct GoalAxis {
    pub(crate) axis_height: i32,
}

#[cfg_attr(not(test), allow(dead_code))]
impl Default for GoalAxis {
    fn default() -> Self {
        Self { axis_height: 120 }
    }
}

/// Any one of `goals`.
#[cfg_attr(not(test), allow(dead_code))]
#[derive(Clone)]
pub(crate) struct GoalComposite {
    pub(crate) goals: Vec<Arc<dyn Goal>>,
}

// `dyn Goal` is not `Debug`, so this cannot be derived: print what is printable.
impl std::fmt::Debug for GoalComposite {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("GoalComposite")
            .field("goals", &self.goals.len())
            .finish()
    }
}

/// Away from `origin`: the heuristic is negated and nothing is ever in it.
#[derive(Clone)]
pub(crate) struct GoalInverted {
    pub(crate) origin: Arc<dyn Goal>,
}

impl std::fmt::Debug for GoalInverted {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("GoalInverted").finish_non_exhaustive()
    }
}

/// A goal as a command stores it: kept, and inverted on request.
#[derive(Clone)]
pub(crate) struct StoredGoal {
    pub(crate) goal: Arc<dyn Goal>,
    pub(crate) inverted: bool,
}

impl StoredGoal {
    pub(crate) fn new(goal: Arc<dyn Goal>) -> Self {
        Self {
            goal,
            inverted: false,
        }
    }

    pub(crate) fn resolve(&self) -> Arc<dyn Goal> {
        if self.inverted {
            Arc::new(GoalInverted {
                origin: self.goal.clone(),
            })
        } else {
            self.goal.clone()
        }
    }

    pub(crate) fn toggle_inverted(&mut self) {
        self.inverted = !self.inverted;
    }
}

impl GoalXZ {
    /// Baritone's mixture of pythagorean and manhattan distance: pathing
    /// walks diagonally or straight, never at `sqrt(x^2 + z^2)`.
    pub(crate) fn calculate(x_diff: f64, z_diff: f64) -> f64 {
        let (x, z) = (x_diff.abs(), z_diff.abs());
        let (straight, diagonal) = if x < z { (z - x, x) } else { (x - z, z) };
        (diagonal * SQRT_2 + straight) * COST_HEURISTIC
    }

    /// The goal `distance` blocks from `origin` towards `yaw` (vanilla's
    /// degrees, 0 facing +z).
    pub(crate) fn from_direction(origin: [f64; 3], yaw: f32, distance: f64) -> Self {
        // Baritone keeps this f32: `float theta = (float) Math.toRadians(yaw)`.
        let theta = f64::from(yaw).to_radians() as f32;
        let theta = f64::from(theta);
        use horizon_core::geometry::trig;
        Self {
            x: (origin[0] - f64::from(trig::sin(theta)) * distance).floor() as i32,
            z: (origin[2] + f64::from(trig::cos(theta)) * distance).floor() as i32,
        }
    }
}

impl GoalYLevel {
    /// The cost of changing `current_y` to `goal_y`: a two-block fall's cost
    /// per block going down, one jump per block going up. The difference is an
    /// i64: a command can name an extreme Y.
    pub(crate) fn calculate(goal_y: i64, current_y: i64) -> f64 {
        if current_y > goal_y {
            cost::fall_n_blocks_cost(2.0) / 2.0 * (current_y - goal_y) as f64
        } else if current_y < goal_y {
            (goal_y - current_y) as f64 * cost::jump_one_block_cost()
        } else {
            0.0
        }
    }
}

impl GoalBlock {
    pub(crate) fn calculate(x_diff: i64, y_diff: i64, z_diff: i64) -> f64 {
        GoalYLevel::calculate(0, y_diff) + GoalXZ::calculate(x_diff as f64, z_diff as f64)
    }
}

impl Goal for GoalBlock {
    fn is_in_goal(&self, n: Node) -> bool {
        n == [self.x, self.y, self.z]
    }

    fn heuristic(&self, n: Node) -> f64 {
        GoalBlock::calculate(
            i64::from(n[0]) - i64::from(self.x),
            i64::from(n[1]) - i64::from(self.y),
            i64::from(n[2]) - i64::from(self.z),
        )
    }
}

impl Goal for GoalXZ {
    fn is_in_goal(&self, n: Node) -> bool {
        n[0] == self.x && n[2] == self.z
    }

    fn heuristic(&self, n: Node) -> f64 {
        GoalXZ::calculate(
            (i64::from(n[0]) - i64::from(self.x)) as f64,
            (i64::from(n[2]) - i64::from(self.z)) as f64,
        )
    }
}

impl Goal for GoalYLevel {
    fn is_in_goal(&self, n: Node) -> bool {
        n[1] == self.level
    }

    fn heuristic(&self, n: Node) -> f64 {
        GoalYLevel::calculate(i64::from(self.level), i64::from(n[1]))
    }
}

impl Goal for GoalNear {
    fn is_in_goal(&self, n: Node) -> bool {
        // In i64, where Java's ints would wrap for far-away positions.
        let dx = i64::from(n[0]) - i64::from(self.x);
        let dy = i64::from(n[1]) - i64::from(self.y);
        let dz = i64::from(n[2]) - i64::from(self.z);
        dx * dx + dy * dy + dz * dz <= i64::from(self.range_sq)
    }

    fn heuristic(&self, n: Node) -> f64 {
        GoalBlock::calculate(
            i64::from(n[0]) - i64::from(self.x),
            i64::from(n[1]) - i64::from(self.y),
            i64::from(n[2]) - i64::from(self.z),
        )
    }

    /// Baritone's PR #1978 scan: the largest inside estimate that stays below
    /// the cheapest outside one, so the estimate never overshoots the goal.
    #[cfg_attr(not(test), allow(dead_code))]
    fn heuristic_here(&self) -> f64 {
        let range = f64::from(self.range_sq).sqrt().ceil() as i32;
        let mut maybe_inside: Vec<f64> = Vec::new();
        let mut min_outside = f64::INFINITY;
        for dx in -range..=range {
            for dy in -range..=range {
                for dz in -range..=range {
                    let p = [self.x + dx, self.y + dy, self.z + dz];
                    let h = self.heuristic(p);
                    if h < min_outside && self.is_in_goal(p) {
                        maybe_inside.push(h);
                    } else {
                        min_outside = min_outside.min(h);
                    }
                }
            }
        }
        maybe_inside
            .into_iter()
            .filter(|&h| h < min_outside)
            .fold(f64::NEG_INFINITY, f64::max)
    }
}

impl Goal for GoalTwoBlocks {
    fn is_in_goal(&self, n: Node) -> bool {
        n[0] == self.x && (n[1] == self.y || n[1] == self.y - 1) && n[2] == self.z
    }

    fn heuristic(&self, n: Node) -> f64 {
        let yd = i64::from(n[1]) - i64::from(self.y);
        GoalBlock::calculate(
            i64::from(n[0]) - i64::from(self.x),
            if yd < 0 { yd + 1 } else { yd },
            i64::from(n[2]) - i64::from(self.z),
        )
    }
}

impl Goal for GoalGetToBlock {
    fn is_in_goal(&self, n: Node) -> bool {
        let yd = if n[1] < self.y {
            n[1] - self.y + 1
        } else {
            n[1] - self.y
        };
        (n[0] - self.x).abs() + yd.abs() + (n[2] - self.z).abs() <= 1
    }

    fn heuristic(&self, n: Node) -> f64 {
        let yd = i64::from(n[1]) - i64::from(self.y);
        let yd = if yd < 0 { yd + 1 } else { yd };
        GoalBlock::calculate(
            i64::from(n[0]) - i64::from(self.x),
            yd,
            i64::from(n[2]) - i64::from(self.z),
        )
    }
}

impl Goal for GoalAxis {
    fn is_in_goal(&self, n: Node) -> bool {
        n[1] == self.axis_height && (n[0] == 0 || n[2] == 0 || n[0].abs() == n[2].abs())
    }

    fn heuristic(&self, n: Node) -> f64 {
        let x = i64::from(n[0]).abs();
        let z = i64::from(n[2]).abs();
        let shrt = x.min(z);
        let lng = x.max(z);
        let diff = lng - shrt;
        // Java widens to double for `Math.min(x, Math.min(z, diff * sqrt(2) / 2))`.
        let flat = (shrt as f64).min(diff as f64 * SQRT_2 / 2.0);
        flat * COST_HEURISTIC
            + GoalYLevel::calculate(i64::from(self.axis_height), i64::from(n[1]))
    }
}

impl Goal for GoalComposite {
    fn is_in_goal(&self, n: Node) -> bool {
        self.goals.iter().any(|g| g.is_in_goal(n))
    }

    fn heuristic(&self, n: Node) -> f64 {
        self.goals
            .iter()
            .map(|g| g.heuristic(n))
            .fold(f64::MAX, f64::min)
    }

    #[cfg_attr(not(test), allow(dead_code))]
    fn heuristic_here(&self) -> f64 {
        self.goals
            .iter()
            .map(|g| g.heuristic_here())
            .fold(f64::MAX, f64::min)
    }
}

impl Goal for GoalInverted {
    fn is_in_goal(&self, _n: Node) -> bool {
        false
    }

    fn heuristic(&self, n: Node) -> f64 {
        -self.origin.heuristic(n)
    }

    #[cfg_attr(not(test), allow(dead_code))]
    fn heuristic_here(&self) -> f64 {
        f64::NEG_INFINITY
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn goal_block_membership_and_heuristic() {
        let goal = GoalBlock { x: 4, y: 10, z: -3 };
        assert!(goal.is_in_goal([4, 10, -3]));
        assert!(!goal.is_in_goal([4, 10, -2]));
        assert!(!goal.is_in_goal([5, 10, -3]));
        assert!(!goal.is_in_goal([4, 11, -3]));
        assert_eq!(
            goal.heuristic([7, 12, 1]),
            GoalXZ::calculate(3.0, 4.0) + GoalYLevel::calculate(0, 2)
        );
        assert_eq!(goal.heuristic_here(), 0.0);
    }

    #[test]
    fn goal_xz_ignores_height_and_mixes_distances() {
        let goal = GoalXZ { x: 5, z: -2 };
        assert!(goal.is_in_goal([5, 64, -2]));
        assert!(goal.is_in_goal([5, -40, -2]));
        assert!(!goal.is_in_goal([5, 64, -1]));
        assert!(!goal.is_in_goal([4, 64, -2]));
        assert_eq!(goal.heuristic([5, 0, -2]), 0.0);
        assert_eq!(GoalXZ::calculate(3.0, 4.0), (3.0 * SQRT_2 + 1.0) * 3.563);
        assert_eq!(GoalXZ::calculate(3.0, 4.0), GoalXZ::calculate(4.0, 3.0));
        assert_eq!(GoalXZ::calculate(3.0, 4.0), GoalXZ::calculate(-3.0, -4.0));
        assert_eq!(GoalXZ::calculate(-3.0, 4.0), GoalXZ::calculate(3.0, -4.0));
    }

    #[test]
    fn goal_y_level_costs_descend_and_ascend() {
        let goal = GoalYLevel { level: 64 };
        assert!(goal.is_in_goal([0, 64, 0]));
        assert!(!goal.is_in_goal([0, 65, 0]));
        assert_eq!(goal.heuristic([0, 64, 0]), 0.0);
        assert_eq!(goal.heuristic([0, 63, 0]), cost::jump_one_block_cost());
        assert_eq!(goal.heuristic([0, 62, 0]), 2.0 * cost::jump_one_block_cost());
        assert_eq!(goal.heuristic([0, 66, 0]), cost::fall_n_blocks_cost(2.0) / 2.0 * 2.0);
        assert_eq!(goal.heuristic([0, 68, 0]), cost::fall_n_blocks_cost(2.0) / 2.0 * 4.0);
    }

    #[test]
    fn goal_near_range_and_heuristic_here() {
        let near = GoalNear {
            x: 0,
            y: 0,
            z: 0,
            range_sq: 9,
        };
        assert!(near.is_in_goal([3, 0, 0]));
        assert!(near.is_in_goal([0, -3, 0]));
        assert!(!near.is_in_goal([3, 1, 0]));

        let near = GoalNear {
            x: 0,
            y: 0,
            z: 0,
            range_sq: 1,
        };
        // The cheapest outside points are the flat diagonals at
        // sqrt(2) * 3.563; the largest inside estimate below them is the
        // descend estimate of the (0,1,0) neighbour.
        assert_eq!(near.heuristic_here(), cost::fall_n_blocks_cost(2.0) / 2.0);
        assert!(near.heuristic_here() <= near.heuristic([1, 0, 1]));
    }

    #[test]
    fn goal_two_blocks_and_get_to_block() {
        let two = GoalTwoBlocks { x: 1, y: 64, z: 2 };
        assert!(two.is_in_goal([1, 64, 2]));
        assert!(two.is_in_goal([1, 63, 2]));
        assert!(!two.is_in_goal([1, 65, 2]));
        assert!(!two.is_in_goal([2, 64, 2]));

        let get = GoalGetToBlock { x: 0, y: 64, z: 0 };
        assert!(get.is_in_goal([0, 64, 0]));
        assert!(get.is_in_goal([1, 64, 0]));
        assert!(get.is_in_goal([0, 65, 0]));
        assert!(get.is_in_goal([0, 63, 0]));
        assert!(!get.is_in_goal([2, 64, 0]));
        assert!(!get.is_in_goal([0, 66, 0]));
    }

    #[test]
    fn goal_axis_is_the_cross_at_its_height() {
        let axis = GoalAxis::default();
        assert_eq!(axis.axis_height, 120);
        for p in [[0, 120, 5], [5, 120, 0], [5, 120, 5], [5, 120, -5]] {
            assert!(axis.is_in_goal(p), "{p:?} is on the axis");
        }
        assert!(!axis.is_in_goal([5, 120, 4]));
        assert!(!axis.is_in_goal([0, 119, 0]));
        assert_eq!(axis.heuristic([0, 120, 0]), 0.0);
        assert_eq!(axis.heuristic([5, 120, 3]), SQRT_2 * 3.563);
        assert_eq!(axis.heuristic([0, 118, 0]), 2.0 * cost::jump_one_block_cost());
    }

    #[test]
    fn goal_composite_is_any_goal_and_the_closest_estimate() {
        let a: Arc<dyn Goal> = Arc::new(GoalBlock { x: 0, y: 0, z: 0 });
        let b: Arc<dyn Goal> = Arc::new(GoalBlock { x: 9, y: 0, z: 0 });
        let composite = GoalComposite { goals: vec![a, b] };
        assert!(composite.is_in_goal([0, 0, 0]));
        assert!(composite.is_in_goal([9, 0, 0]));
        assert!(!composite.is_in_goal([5, 0, 0]));
        assert_eq!(composite.heuristic([1, 0, 0]), 3.563);
        assert_eq!(composite.heuristic_here(), 0.0);

        let empty = GoalComposite { goals: Vec::new() };
        assert!(!empty.is_in_goal([0, 0, 0]));
        assert_eq!(empty.heuristic([0, 0, 0]), f64::MAX);
        assert_eq!(empty.heuristic_here(), f64::MAX);
    }

    #[test]
    fn goal_inverted_is_never_inside_and_negates() {
        let base: Arc<dyn Goal> = Arc::new(GoalBlock { x: 0, y: 0, z: 0 });
        let inverted = GoalInverted {
            origin: base.clone(),
        };
        assert!(!inverted.is_in_goal([0, 0, 0]));
        assert_eq!(inverted.heuristic([3, 1, 0]), -base.heuristic([3, 1, 0]));
        assert_eq!(inverted.heuristic_here(), f64::NEG_INFINITY);
    }

    #[test]
    fn goal_xz_from_direction_follows_yaw() {
        let origin = [0.0, 64.0, 0.0];
        assert_eq!(GoalXZ::from_direction(origin, 0.0, 10.0), GoalXZ { x: 0, z: 10 });
        assert_eq!(GoalXZ::from_direction(origin, 90.0, 10.0).x, -10);
        assert_eq!(GoalXZ::from_direction(origin, 180.0, 10.0).z, -10);
    }

    #[test]
    fn stored_goal_resolves_plain_and_inverted() {
        let base: Arc<dyn Goal> = Arc::new(GoalBlock { x: 1, y: 2, z: 3 });
        let mut stored = StoredGoal::new(base.clone());
        assert!(stored.resolve().is_in_goal([1, 2, 3]));
        stored.toggle_inverted();
        let inverted = stored.resolve();
        assert!(!inverted.is_in_goal([1, 2, 3]));
        assert_eq!(inverted.heuristic([4, 2, 3]), -base.heuristic([4, 2, 3]));
        assert_eq!(inverted.heuristic_here(), f64::NEG_INFINITY);
        stored.toggle_inverted();
        assert!(stored.resolve().is_in_goal([1, 2, 3]));
    }
}
