//! `/goto`, `/goal`, `/path`, `/pause` and the rest of the navigator's
//! commands (game/player_navigation.rs). They are local client commands
//! parsed from their own tree; `/stop` is local too unless the server has one
//! of its own (game/player_navigation_glue.rs).
use super::{Arg, CommandError, Context, Game, R};
use horizon_client::text::Text;
use std::sync::Arc;

use super::super::agent::navigation::Goal;
use super::super::player_navigation::{
    NavOptions,
    goal::{GoalBlock, GoalNear, GoalXZ, GoalYLevel, StoredGoal},
};

fn missing_position() -> CommandError {
    CommandError::new(Text::translate(
        "horizon.command.goto.missing_position",
        &[],
    ))
}

fn unknown_navigation() -> CommandError {
    CommandError::new(Text::translate(
        "horizon.command.navigation.unknown",
        &[],
    ))
}

impl Game<'_> {
    /// The navigator's tree: `/goto`, `/goal` and `/path` with their flags,
    /// `/stop`, `/pause`, `/resume`, `/invert`, `/thisway`, `/surface` and the
    /// aliases Baritone knows, registered on `root`.
    pub(in crate::game) fn register_navigation(
        d: &mut horizon_client::command::Dispatcher,
        root: usize,
    ) {
        use horizon_client::command::args::ArgType;
        // Baritone's flags after a position: each is a leaf, or leads to the
        // flags not used before it, so they come in any order and at most
        // once. `near` is only offered by the three-coordinate `/goto`.
        fn options(
            d: &mut horizon_client::command::Dispatcher,
            node: usize,
            used: &[&str],
            command: &'static str,
            near: bool,
        ) {
            use horizon_client::command::args::ArgType;
            const FLAGS: [(&str, bool); 4] = [
                ("near", true),
                ("sprint", false),
                ("sneak", false),
                ("timeout", true),
            ];
            for (flag, takes_value) in FLAGS {
                if used.contains(&flag) || (flag == "near" && !near) {
                    continue;
                }
                let f = d.literal(node, flag);
                let mut used = used.to_vec();
                used.push(flag);
                let next = if takes_value {
                    let max = if flag == "near" { 16.0 } else { 3.0e7 };
                    d.argument(f, flag, ArgType::Double { min: 0.0, max })
                } else {
                    f
                };
                d.executes(next, command);
                options(d, next, &used, command, near);
            }
        }
        let goto = d.literal(root, "goto");
        let location = d.argument(goto, "location", ArgType::Vec3 { center: false });
        d.executes(location, "goto");
        options(d, location, &[], "goto", true);
        let xz = d.argument(goto, "xz", ArgType::Vec2 { center: true });
        d.executes(xz, "goto.xz");
        options(d, xz, &[], "goto.xz", false);
        let y = d.argument(goto, "y", ArgType::Angle);
        d.executes(y, "goto.y");
        options(d, y, &[], "goto.y", false);

        let goal = d.literal(root, "goal");
        d.executes(goal, "goal.here");
        for clear in ["reset", "clear", "none"] {
            let n = d.literal(goal, clear);
            d.executes(n, "goal.clear");
        }
        let gxyz = d.argument(goal, "location", ArgType::Vec3 { center: false });
        d.executes(gxyz, "goal.set");
        let gxz = d.argument(goal, "xz", ArgType::Vec2 { center: true });
        d.executes(gxz, "goal.set");
        let gy = d.argument(goal, "y", ArgType::Angle);
        d.executes(gy, "goal.set");

        let path = d.literal(root, "path");
        d.executes(path, "path.start");
        options(d, path, &[], "path.start", false);
        let status = d.literal(path, "status");
        d.executes(status, "path.status");

        for stop in ["stop", "c", "cancel"] {
            let n = d.literal(root, stop);
            d.executes(n, "navigation.stop");
        }
        for pause in ["pause", "p", "paws"] {
            let n = d.literal(root, pause);
            d.executes(n, "navigation.pause");
        }
        for resume in ["resume", "r", "unpause", "unpaws"] {
            let n = d.literal(root, resume);
            d.executes(n, "navigation.resume");
        }
        let paused = d.literal(root, "paused");
        d.executes(paused, "navigation.paused");
        let invert = d.literal(root, "invert");
        d.executes(invert, "navigation.invert");
        for thisway in ["thisway", "forward"] {
            let n = d.literal(root, thisway);
            let distance = d.argument(
                n,
                "distance",
                ArgType::Double {
                    min: 0.0,
                    max: 3.0e7,
                },
            );
            d.executes(distance, "navigation.thisway");
        }
        for surface in ["surface", "top"] {
            let n = d.literal(root, surface);
            d.executes(n, "navigation.surface");
        }
    }

    pub(super) fn cmd_navigation(&mut self, id: &str, ctx: &Context) -> R<i32> {
        match id {
            "goto" | "goto.xz" | "goto.y" => self.cmd_goto(id, ctx),
            "goal.here" | "goal.set" | "goal.clear" => self.cmd_goal(id, ctx),
            "path.start" => self.cmd_path_start(ctx),
            "path.status" => self.cmd_path_status(),
            "navigation.stop" => self.cmd_navigation_stop(),
            "navigation.pause" => self.cmd_navigation_pause(),
            "navigation.resume" => self.cmd_navigation_resume(),
            "navigation.paused" => self.cmd_navigation_paused(),
            "navigation.invert" => self.cmd_navigation_invert(),
            "navigation.thisway" => self.cmd_navigation_thisway(ctx),
            "navigation.surface" => self.cmd_navigation_surface(),
            _ => Err(unknown_navigation()),
        }
    }

    /// The options the flags after a position name: `sprint`, `sneak` and a
    /// timeout in seconds (default 60), kept in ticks.
    fn navigation_options(ctx: &Context) -> NavOptions {
        let timeout = match ctx.get("timeout") {
            Some(Arg::Double(v)) => *v,
            _ => 60.0,
        };
        NavOptions::new(
            ctx.has("sprint"),
            ctx.has("sneak"),
            (timeout * 20.0).round().max(1.0) as u64,
        )
    }

    /// The block the source stands in: `/goal here`'s goal.
    fn navigation_origin(&self) -> [f64; 3] {
        let p = self.source_position();
        [p[0].floor(), (p[1] + 0.1251).floor(), p[2].floor()]
    }

    /// The goal a `location` (xyz), `xz` or `y` argument names, resolved from
    /// the source, with the text the feedback prints.
    fn navigation_goal_arg(&self, ctx: &Context) -> R<(Arc<dyn Goal>, String)> {
        if let Some(Arg::Coords(c)) = ctx.get("location") {
            let [x, y, z] = self.resolve_coords(c);
            let (x, y, z) = (x.floor() as i32, y.floor() as i32, z.floor() as i32);
            return Ok((Arc::new(GoalBlock { x, y, z }), format!("{x} {y} {z}")));
        }
        if let Some(Arg::Coords(c)) = ctx.get("xz") {
            let [x, _, z] = self.resolve_coords(c);
            let (x, z) = (x.floor() as i32, z.floor() as i32);
            return Ok((Arc::new(GoalXZ { x, z }), format!("{x} {z}")));
        }
        if let Some(Arg::Angle(a)) = ctx.get("y") {
            let y = a.get(self.source_position()[1]).floor() as i32;
            return Ok((Arc::new(GoalYLevel { level: y }), format!("y {y}")));
        }
        Err(missing_position())
    }

    fn cmd_goto(&mut self, id: &str, ctx: &Context) -> R<i32> {
        let (goal, label): (Arc<dyn Goal>, String) = if id == "goto" {
            let Some(Arg::Coords(c)) = ctx.get("location") else {
                return Err(missing_position());
            };
            let [x, y, z] = self.resolve_coords(c);
            let (x, y, z) = (x.floor() as i32, y.floor() as i32, z.floor() as i32);
            let goal: Arc<dyn Goal> = match ctx.get("near") {
                Some(Arg::Double(near)) => Arc::new(GoalNear {
                    x,
                    y,
                    z,
                    range_sq: (near * near).round().clamp(0.0, 256.0) as i32,
                }),
                _ => Arc::new(GoalBlock { x, y, z }),
            };
            (goal, format!("{x} {y} {z}"))
        } else {
            self.navigation_goal_arg(ctx)?
        };
        let options = Self::navigation_options(ctx);
        self.set_goal_and_path(StoredGoal::new(goal), options)?;
        self.feedback(Text::translate(
            "horizon.command.goto.started",
            &[Text::literal(label)],
        ));
        Ok(1)
    }

    fn cmd_goal(&mut self, id: &str, ctx: &Context) -> R<i32> {
        match id {
            "goal.here" => {
                let [x, y, z] = self.navigation_origin();
                let (x, y, z) = (x as i32, y as i32, z as i32);
                let goal: Arc<dyn Goal> = Arc::new(GoalBlock { x, y, z });
                self.navigation_goal = Some(StoredGoal::new(goal));
                self.feedback(Text::translate(
                    "horizon.command.goal.set",
                    &[Text::literal(format!("{x} {y} {z}"))],
                ));
                Ok(1)
            }
            "goal.set" => {
                let (goal, label) = self.navigation_goal_arg(ctx)?;
                self.navigation_goal = Some(StoredGoal::new(goal));
                self.feedback(Text::translate(
                    "horizon.command.goal.set",
                    &[Text::literal(label)],
                ));
                Ok(1)
            }
            _ => {
                if self.navigation_goal.take().is_none() {
                    return Err(CommandError::new(Text::translate(
                        "horizon.command.goal.nothing_to_clear",
                        &[],
                    )));
                }
                self.feedback(Text::translate("horizon.command.goal.cleared", &[]));
                Ok(1)
            }
        }
    }

    fn cmd_path_start(&mut self, ctx: &Context) -> R<i32> {
        self.path_to_stored_goal(Self::navigation_options(ctx))?;
        self.feedback(Text::translate("horizon.command.path.started", &[]));
        Ok(1)
    }

    fn cmd_navigation_stop(&mut self) -> R<i32> {
        use super::super::player_navigation::NavigationResult;
        if self.player_navigator.is_none() {
            return Err(CommandError::new(Text::translate(
                "horizon.command.stop.nothing",
                &[],
            )));
        }
        self.end_navigation(Some(NavigationResult::Cancelled));
        Ok(1)
    }

    fn cmd_navigation_pause(&mut self) -> R<i32> {
        self.pause_navigation()?;
        self.feedback(Text::translate("horizon.command.pause.paused", &[]));
        Ok(1)
    }

    fn cmd_navigation_resume(&mut self) -> R<i32> {
        self.resume_navigation()?;
        self.feedback(Text::translate("horizon.command.resume.resumed", &[]));
        Ok(1)
    }

    fn cmd_navigation_paused(&mut self) -> R<i32> {
        let key = if self.navigation_is_paused() {
            "horizon.command.paused.yes"
        } else {
            "horizon.command.paused.no"
        };
        self.feedback(Text::translate(key, &[]));
        Ok(1)
    }

    fn cmd_navigation_invert(&mut self) -> R<i32> {
        let (resolved, inverted) = {
            let Some(stored) = self.navigation_goal.as_mut() else {
                return Err(CommandError::new(Text::translate(
                    "horizon.command.invert.no_goal",
                    &[],
                )));
            };
            stored.toggle_inverted();
            (stored.resolve(), stored.inverted)
        };
        if let Err(e) = self.start_navigation(resolved, NavOptions::default()) {
            // No navigation follows a failed start: keep the stored goal as
            // it was.
            if let Some(stored) = self.navigation_goal.as_mut() {
                stored.toggle_inverted();
            }
            return Err(e);
        }
        self.feedback(Text::translate(
            if inverted {
                "horizon.command.invert.inverted"
            } else {
                "horizon.command.invert.restored"
            },
            &[],
        ));
        Ok(1)
    }

    fn cmd_navigation_thisway(&mut self, ctx: &Context) -> R<i32> {
        let Some(Arg::Double(distance)) = ctx.get("distance") else {
            return Err(super::err("command.failed", &[]));
        };
        let goal = GoalXZ::from_direction(self.source_position(), self.yaw, *distance);
        let label = format!("{} {}", goal.x, goal.z);
        self.navigation_goal = Some(StoredGoal::new(Arc::new(goal)));
        self.feedback(Text::translate(
            "horizon.command.thisway.set",
            &[Text::literal(label)],
        ));
        Ok(1)
    }

    fn cmd_navigation_surface(&mut self) -> R<i32> {
        // `/surface` takes no flags: the defaults are all it can name.
        let options = NavOptions::default();
        let p = self.source_position();
        let (x, z) = (p[0].floor() as i32, p[2].floor() as i32);
        let feet = (p[1] + 0.1251).floor() as i32;
        // The heightmap reads the world through one facts borrow, dropped
        // before the feedback below needs the game again. An unloaded column
        // has no surface to stand on.
        let surface = if self.world.chunks.contains_key(&(x >> 4, z >> 4)) {
            let facts = self.res.facts();
            let air = |state| {
                matches!(
                    &*facts.get(state).name,
                    "minecraft:air" | "minecraft:cave_air" | "minecraft:void_air"
                )
            };
            Some(self.world.world_surface(x, z, air))
        } else {
            None
        };
        let Some(top) = surface else {
            self.feedback(Text::translate("horizon.command.surface.none", &[]));
            return Ok(0);
        };
        if feet >= top {
            self.feedback(Text::translate("horizon.command.surface.already", &[]));
            return Ok(1);
        }
        let goal: Arc<dyn Goal> = Arc::new(GoalBlock { x, y: top, z });
        self.set_goal_and_path(StoredGoal::new(goal), options)?;
        self.feedback(Text::translate(
            "horizon.command.goto.started",
            &[Text::literal(format!("{x} {top} {z}"))],
        ));
        Ok(1)
    }

    fn cmd_path_status(&mut self) -> R<i32> {
        use super::super::player_navigation::{NavigationResult, NavigationStatus};
        if self.navigation_is_paused() {
            self.feedback(Text::translate("horizon.command.path.paused", &[]));
            return Ok(1);
        }
        let Some(nav) = self.player_navigator.as_ref() else {
            self.feedback(Text::translate("horizon.command.path.idle", &[]));
            return Ok(0);
        };
        let status = nav.status(self.ticks);
        let message = match status {
            NavigationStatus::Following {
                aim,
                waypoint,
                waypoints,
                distance,
                ..
            } => Text::translate(
                "horizon.command.path.following",
                &[
                    Text::literal(format!("{waypoint}/{waypoints}")),
                    Text::literal(format!("{distance:.1}")),
                    Text::literal(format!("{:.1} {:.1} {:.1}", aim[0], aim[1], aim[2])),
                ],
            ),
            NavigationStatus::Done(result) => {
                let key = match result {
                    NavigationResult::Reached => "horizon.command.goto.reached",
                    NavigationResult::TimedOut => "horizon.command.goto.timed_out",
                    NavigationResult::Blocked => "horizon.command.goto.blocked",
                    NavigationResult::Cancelled => "horizon.command.stop.stopped",
                    NavigationResult::Interrupted => "horizon.command.goto.interrupted",
                };
                Text::translate(
                    "horizon.command.path.done",
                    &[Text::translate(key, &[])],
                )
            }
            NavigationStatus::Idle => Text::translate("horizon.command.path.idle", &[]),
        };
        self.feedback(message);
        Ok(1)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use horizon_client::command::{Dispatcher, Registries};

    /// The command id `input` runs in the navigator's own tree.
    fn executable(input: &str) -> Option<&'static str> {
        let mut d = Dispatcher::new();
        Game::register_navigation(&mut d, 0);
        d.parse(input, &Registries::default())
            .executable()
            .ok()
            .map(|(_, command)| command)
    }

    fn assert_commands(cases: &[(&str, &str)]) {
        for &(input, id) in cases {
            assert_eq!(executable(input), Some(id), "{input}");
        }
    }

    #[test]
    fn goto_arguments_pick_their_shape() {
        assert_commands(&[
            ("goto 10", "goto.y"),
            ("goto ~", "goto.y"),
            ("goto 10 20", "goto.xz"),
            ("goto ~ ~", "goto.xz"),
            ("goto 10 20 30", "goto"),
            ("goto ~ ~ ~", "goto"),
        ]);
    }

    #[test]
    fn goto_flags_come_in_any_order_and_at_most_once() {
        assert_eq!(executable("goto 1 2 3 near 3 sprint"), Some("goto"));
        assert_eq!(executable("goto 1 2 3 sprint near 3"), Some("goto"));
        assert_eq!(executable("goto 1 2 3 sprint sprint"), None);
    }

    #[test]
    fn goal_takes_a_position_or_clears() {
        assert_commands(&[
            ("goal 10", "goal.set"),
            ("goal 10 20", "goal.set"),
            ("goal 10 20 30", "goal.set"),
            ("goal", "goal.here"),
            ("goal reset", "goal.clear"),
        ]);
    }

    #[test]
    fn path_and_the_navigator_controls() {
        assert_commands(&[
            ("path", "path.start"),
            ("path status", "path.status"),
            ("stop", "navigation.stop"),
            ("cancel", "navigation.stop"),
            ("pause", "navigation.pause"),
            ("resume", "navigation.resume"),
            ("paused", "navigation.paused"),
            ("invert", "navigation.invert"),
            ("thisway 10", "navigation.thisway"),
            ("forward 10", "navigation.thisway"),
            ("surface", "navigation.surface"),
            ("top", "navigation.surface"),
        ]);
    }
}
