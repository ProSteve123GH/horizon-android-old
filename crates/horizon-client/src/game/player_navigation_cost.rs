//! Baritone's movement costs (ActionCosts), in ticks: what one search step
//! between two nodes costs. The movement set is Horizon's (four directions,
//! one-block jumps, drops of up to three), so the composition below is an
//! approximation; the constants are Baritone's exactly.
use super::agent::navigation::{Cell, Node};

pub(crate) const WALK_ONE_BLOCK_COST: f64 = 20.0 / 4.317;
pub(crate) const WALK_ONE_IN_WATER_COST: f64 = 20.0 / 2.2;
pub(crate) const SNEAK_ONE_BLOCK_COST: f64 = 20.0 / 1.3;
pub(crate) const SPRINT_ONE_BLOCK_COST: f64 = 20.0 / 5.612;
#[cfg_attr(not(test), allow(dead_code))]
pub(crate) const SPRINT_MULTIPLIER: f64 = SPRINT_ONE_BLOCK_COST / WALK_ONE_BLOCK_COST;
pub(crate) const WALK_OFF_BLOCK_COST: f64 = WALK_ONE_BLOCK_COST * 0.8;
pub(crate) const CENTER_AFTER_FALL_COST: f64 = WALK_ONE_BLOCK_COST - WALK_OFF_BLOCK_COST;
/// Baritone's `jumpPenalty`: what an ascend adds over a jump's own cost.
pub(crate) const JUMP_PENALTY: f64 = 2.0;

/// How the player walks: sprinting and sneaking change what a block costs.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(crate) struct WalkCosts {
    pub sprint: bool,
    pub sneak: bool,
}

impl WalkCosts {
    /// One step from `from` to `to`, whose cell is `to_cell`, in ticks.
    pub(crate) fn step(&self, from: Node, to: Node, to_cell: Cell) -> f64 {
        let dy = to[1] - from[1];
        let base = if to_cell.fluid {
            WALK_ONE_IN_WATER_COST
        } else if self.sneak {
            SNEAK_ONE_BLOCK_COST
        } else if self.sprint {
            SPRINT_ONE_BLOCK_COST
        } else {
            WALK_ONE_BLOCK_COST
        };
        match dy {
            0 => base,
            // MovementAscend: the jump cost, floored at walking a block.
            1 => WALK_ONE_BLOCK_COST.max(jump_one_block_cost()) + JUMP_PENALTY,
            // MovementDescend: one block down, then centring after the fall.
            -1 => WALK_OFF_BLOCK_COST + fall_n_blocks_cost(1.0).max(CENTER_AFTER_FALL_COST),
            // MovementFall: deeper, with no centring and no water discount.
            d if d < 0 => WALK_OFF_BLOCK_COST + fall_n_blocks_cost(f64::from(-d)),
            _ => f64::INFINITY,
        }
    }
}

/// Baritone's `velocity(tickCount)`: how far a fall has gone after `ticks`.
fn velocity(ticks: f64) -> f64 {
    (horizon_core::jmath::pow(0.98, ticks) - 1.0) * -3.92
}

/// Baritone's `distanceToTicks`: how many ticks a fall of `blocks` takes.
pub(crate) fn fall_n_blocks_cost(blocks: f64) -> f64 {
    if blocks.is_nan() || blocks <= 0.0 {
        return 0.0;
    }
    if blocks.is_infinite() {
        return f64::INFINITY;
    }
    let mut ticks = 0.0;
    let mut fallen = 0.0;
    loop {
        let step = velocity(ticks);
        if fallen + step >= blocks {
            return ticks + (blocks - fallen) / step;
        }
        fallen += step;
        ticks += 1.0;
    }
}

/// How many ticks a one-block jump costs (Baritone's JUMP_ONE_BLOCK_COST).
pub(crate) fn jump_one_block_cost() -> f64 {
    fall_n_blocks_cost(1.25) - fall_n_blocks_cost(0.25)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn approx(actual: f64, expected: f64) {
        assert!(
            (actual - expected).abs() < 1e-9,
            "{actual} is not {expected} within 1e-9"
        );
    }

    #[test]
    fn costs_order_sprint_walk_water_sneak() {
        assert!(SPRINT_ONE_BLOCK_COST < WALK_ONE_BLOCK_COST);
        assert!(WALK_ONE_BLOCK_COST < WALK_ONE_IN_WATER_COST);
        assert!(WALK_ONE_IN_WATER_COST < SNEAK_ONE_BLOCK_COST);
    }

    #[test]
    fn fall_costs_match_baritone() {
        approx(fall_n_blocks_cost(1.0), 5.614724090637818);
        approx(fall_n_blocks_cost(2.0), 7.788078404071101);
        approx(fall_n_blocks_cost(3.0), 9.468673486383274);
        assert_eq!(fall_n_blocks_cost(0.0), 0.0);
        assert_eq!(fall_n_blocks_cost(f64::NAN), 0.0);
        assert_eq!(fall_n_blocks_cost(f64::INFINITY), f64::INFINITY);
        let blocks = [0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 2.5, 3.0, 4.0];
        for pair in blocks.windows(2) {
            assert!(
                fall_n_blocks_cost(pair[0]) < fall_n_blocks_cost(pair[1]),
                "a {} block fall should cost less than a {} block one",
                pair[0],
                pair[1]
            );
        }
    }

    #[test]
    fn jump_cost_matches_baritone() {
        approx(jump_one_block_cost(), 3.163397248098738);
    }

    #[test]
    fn sprint_is_the_walk_cost_scaled() {
        approx(SPRINT_ONE_BLOCK_COST, WALK_ONE_BLOCK_COST * SPRINT_MULTIPLIER);
    }

    #[test]
    fn step_costs() {
        let walk = WalkCosts::default();
        let dry = Cell::default();
        let from = [0, 0, 0];
        let flat = walk.step(from, [1, 0, 0], dry);
        approx(flat, WALK_ONE_BLOCK_COST);
        let water = walk.step(from, [1, 0, 0], Cell { fluid: true, ..Cell::default() });
        approx(water, WALK_ONE_IN_WATER_COST);
        let sneaking_sprinting = WalkCosts { sprint: true, sneak: true };
        approx(sneaking_sprinting.step(from, [1, 0, 0], dry), SNEAK_ONE_BLOCK_COST);
        let up = walk.step(from, [1, 1, 0], dry);
        assert!(up > flat);
        approx(up, WALK_ONE_BLOCK_COST.max(jump_one_block_cost()) + JUMP_PENALTY);
        let drop_one = walk.step(from, [1, -1, 0], dry);
        let drop_two = walk.step(from, [1, -2, 0], dry);
        assert!(drop_two > drop_one);
        assert!(drop_two.is_finite());
        // A deep drop has no water discount: the fall cost is the same wet.
        let water = Cell {
            fluid: true,
            ..Cell::default()
        };
        approx(walk.step(from, [1, -3, 0], water), walk.step(from, [1, -3, 0], dry));
    }
}
