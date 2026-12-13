# Player navigation

`/goto` and the commands around it are a Baritone-style walking navigator in the client. It searches the
loaded terrain for a route to a goal with Baritone's goals, movement costs and A*, then follows the route
tick by tick by pressing the keys a player would: forward, jump, sprint and sneak. It walks only: it does
not break or place blocks. The commands are local, typed in chat with a leading slash and read by your
client instead of being sent to the server, and the navigator drives only your own player.

## Commands

| Command | Aliases | Arguments | What it does |
| --- | --- | --- | --- |
| `/goto` | | `<x> <y> <z>`, `<x> <z>` or `<y>`, then flags | Stores the goal and starts walking to it |
| `/goal` | | none, `<x> <y> <z>` / `<x> <z>` / `<y>`, or `reset` / `clear` / `none` | Stores the goal without walking (none: the block you stand in), or clears it |
| `/path` | | `sprint`, `sneak`, `timeout <seconds>` | Starts walking to the stored goal |
| `/path status` | | | What the navigator is doing |
| `/stop` | `/cancel`, `/c` | | Stops the navigation |
| `/pause` | `/p`, `/paws` | | Holds it: its keys are released and the timeout stops |
| `/resume` | `/r`, `/unpause`, `/unpaws` | | Continues a paused navigation |
| `/paused` | | | Says whether it is paused |
| `/invert` | | | Inverts the stored goal and starts; again restores it |
| `/thisway` | `/forward` | `<distance>` | Stores a goal that far ahead along the view |
| `/surface` | `/top` | | Walks to the top of your column |

Flags after a `/goto` position come in any order and at most once: `near <radius>` (only with the three
coordinates; the default is the exact block), `sprint`, `sneak` and `timeout <seconds>` (default 60).
`/path` takes `sprint`, `sneak` and `timeout` too.

Coordinates are resolved like other Horizon commands: `~` is relative to your feet and `^` is local to
your view, so `/goto ~ ~10 ~` aims ten blocks above where you stand.

## Goal forms

| Written as | Goal | Meaning |
| --- | --- | --- |
| `/goto 100 64 -20` | `GoalBlock` | That exact block |
| `/goto 100 -20` | `GoalXZ` | That column, at any height |
| `/goto 64` | `GoalYLevel` | That Y level |
| `/goto 100 64 -20 near 3` | `GoalNear` | Within 3 blocks of it |
| `/goal 100 64 -20` | `GoalBlock` | Stored only; `/path` walks there |
| `/goal reset` | | Clears the stored goal |
| `/invert` | `GoalInverted` | Walks away from the stored goal instead |
| `/thisway 50` | `GoalXZ` | 50 blocks ahead along your view |
| `/surface` | `GoalBlock` | The top of your column |

`/goal` with no position stores the block you stand in. `/path status` reports the waypoint, the
distance and where the navigator aims, or how the last navigation ended.

An example session:

```text
/goto 100 64 -20 near 3
/path status
/pause
/resume
/invert
/stop
```

An inverted goal is never reached, so it ends on timeout, a block or `/stop`.

## How it walks

- Four directions only (north, south, east, west). It climbs one block, drops up to three, crosses water
  (priced higher), never walks into lava, and stops at the edge of the loaded chunks: a route never
  leaves terrain the client has loaded.
- It turns your view at the next waypoint and presses forward, jump, sprint and sneak; it releases them
  when the navigation ends.
- It does not break or place blocks, open doors or climb ladders.
- Costs are Baritone's `ActionCosts`, in ticks: walking `20 / 4.317`, sprinting `20 / 5.612`, water
  `20 / 2.2`, sneaking `20 / 1.3`, with jumps and falls from vanilla's fall curve, and the heuristic
  `costHeuristic` 3.563.
- The search is Baritone's A*: `f64` costs, the best-so-far coefficient backoff 1.5..10, a partial path
  followed only if it gets at least 5 blocks from the start, 0.01 minimum improvement, and a 30,000
  expansion budget (a fixed budget where Baritone stops on time).
- The timeout defaults to 60 seconds and does not run while paused. Opening chat pauses the navigation
  too; a manual `/pause` keeps it held after the chat closes.
- If it makes no progress for six seconds it replans, up to three times, then reports the route blocked.
- It ends when it arrives, times out, is blocked, is stopped, or ends early (death, a change of
  dimension, another screen, no player).

## Baritone parity

| Part | Status | Notes |
| --- | --- | --- |
| Goals | Done | `GoalBlock`, `GoalXZ`, `GoalYLevel`, `GoalNear`, `GoalTwoBlocks`, `GoalGetToBlock`, `GoalAxis`, `GoalComposite`, `GoalInverted`; the last four are not reachable from commands yet |
| A* core | Done | Baritone's `AStarPathFinder`: best-so-far coefficients, partial-path minimum, minimum improvement |
| Cost constants | Done | Baritone's `ActionCosts` values and the vanilla fall curve |
| Command surface | Done | `/goto`, `/goal`, `/path`, `/stop`, `/pause`, `/resume`, `/paused`, `/invert`, `/thisway`, `/surface` and their aliases |
| Movement | Partial | Four directions: no diagonals, parkour, ladders, doors, block breaking or placing |
| Search | Partial | Synchronous, with a fixed 30,000-expansion budget instead of Baritone's time limit |
| Mining, building, farming | Not done | It never changes the world |
| Exploring, following | Not done | |
| `sel`, schematics, waypoints | Not done | |
| Elytra | Not done | |
| Settings, process stack | Not done | |
| `goto <block>` | Not done | `/goto` takes coordinates, not a block name |

## Notes

- Local: the client reads the command line and runs the navigator; nothing is sent to the server. The
  exception is a name the server owns: `/stop` (and its aliases) goes to a server that has its own
  `/stop` you may run, and a client mod's command is never shadowed.
- It drives only your own player, in single player or on a server. It refuses to act for a LAN guest's
  body, whose movement comes from that guest's own client.
- The route is searched in the dimension you are in; changing dimension ends it.

## For developers

| File | What it holds |
| --- | --- |
| `crates/horizon-client/src/game/player_navigation.rs` | The navigator: `PlayerNavigator` following a route, the search wrapper and the cell query |
| `crates/horizon-client/src/game/player_navigation_goal.rs` | Baritone's goals and their heuristics |
| `crates/horizon-client/src/game/player_navigation_cost.rs` | Baritone's `ActionCosts` and the fall curve |
| `crates/horizon-client/src/game/agent_navigation.rs` | The A* searches: `find_path_to` (Baritone's) for the navigator, `find_path` for the agent's `goto` |
| `crates/horizon-client/src/game/player_navigation_glue.rs` | The game binding: fields, the per-tick follow, the commands' dispatch |
| `crates/horizon-client/src/game/commands/navigation.rs` | The command tree and handlers |
