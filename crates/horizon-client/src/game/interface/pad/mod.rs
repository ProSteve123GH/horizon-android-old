//! Controllers through gilrs (Horizon's own; docs/controllers.md): the
//! active pad's state each loop iteration, its button edges dispatched as
//! the vanilla key mappings they are bound to, the left stick as an analog
//! move vector and the right stick turning the view. `horizon-ctl pad`
//! injects a virtual pad on top of the real one.
use super::event_loop::EventLoopCtl;
use super::{Game, Screen};
use horizon_client::actions::Action;
use horizon_client::held::Source;
use horizon_client::{
    Result,
    controller_notice::{Notice, NoticeId, Priority},
    controller_ui::Device,
    flickstick::FlickStick,
    gamepad::{self, Button, Edges, GlyphOf, GlyphStyle, MenuJob, PadState, Route, Rumble},
    keymapping::SNEAK,
    pad_glyph::{Glyph, Glyphs},
};
use horizon_client_input::radial;
use serde_json::{Value, json};
use std::time::{Duration, Instant};
use winit::event::MouseButton;
use winit::keyboard::KeyCode;

/// Only answers from mods are validated here. Widen before measuring so even very large finite
/// axes keep their ratio instead of overflowing to infinity.
fn bounded_move_override(direction: [f32; 2]) -> Option<[f32; 2]> {
    let [left, forward] = direction.map(f64::from);
    if !left.is_finite() || !forward.is_finite() {
        return None;
    }
    let length_squared = left * left + forward * forward;
    if length_squared <= 1.0 {
        return Some(direction);
    }
    let length = length_squared.sqrt();
    Some([(left / length) as f32, (forward / length) as f32])
}

pub(super) const HELP: &[&str] = &[
    "pad BUTTON down|up|tap         a virtual controller button (south east west north lb rb lt rt select start ls rs up down left right)",
    "pad stick left|right X Y       tilt a virtual stick (-1..1, up positive); 0 0 centres it",
    "pad trigger left|right VALUE   pull a virtual trigger (0..1)",
    "pad release                    centre and release the virtual controller (as an unplug: the radial menu cancels)",
    "pad focus true|false           the window gains or loses the focus, as a window focus event does",
    "pad status                     connected controllers, the active one and its state",
    "pad connection connected [FAMILY]|disconnected   as if a controller (PlayStation unless FAMILY) came or went at this game's own reader",
    "pad family xbox|playstation|nintendo|auto   the pad playing is that family's (its glyphs; a Nintendo one's letters)",
];

/// A pad family `pad` names; `auto` is a pad of no known maker.
fn style_named(name: &str) -> Result<GlyphStyle> {
    GlyphStyle::ALL
        .into_iter()
        .find(|style| style.name() == name)
        .ok_or_else(|| {
            format!("family must be xbox, playstation, nintendo or auto, not {name}").into()
        })
}

/// The controllers and the state the game last acted on.
#[derive(Default)]
pub(super) struct Pads {
    #[cfg(target_os = "android")]
    pub(super) custom_keys: std::collections::HashSet<KeyCode>,
    #[cfg(target_os = "android")]
    pub(super) hardware_keys: std::collections::HashSet<KeyCode>,
    #[cfg(target_os = "android")]
    last_input_mode: Option<horizon_client::android_gamepad::InputMode>,
    #[cfg(target_os = "android")]
    pub(super) touch_shield: bool,
    #[cfg(target_os = "android")]
    pub(super) touch: horizon_client::touch::TouchControls,
    /// Keep a released tap's ray until the tick consumed its queued click.
    #[cfg(target_os = "android")]
    pub(super) touch_aim: Option<[f32; 2]>,
    #[cfg(target_os = "android")]
    pub(super) touch_ui: horizon_client::touch_ui::TouchUi,
    /// Splitscreen: this player's pad, read by `PadRouter` for every game, instead of the pads.
    pub(super) feed: Option<PadState>,
    /// The pad behind `feed`.
    feed_source: Option<PadId>,
    /// The real controllers and the DualSense's output.
    #[cfg(all(feature = "controllers", not(target_os = "android")))]
    devices: hardware::Devices,
    /// The virtual pad of `horizon-ctl pad`.
    injected: PadState,
    /// The virtual pad was in use at the last poll.
    virtual_input: bool,
    /// Buttons a `pad ... tap` releases at the next poll.
    taps: Vec<Button>,
    pub(super) edges: Edges,
    activity: gamepad::Activity,
    context: Option<Context>,
    blocked_sticks: [bool; 2],
    /// Releases use the action that received the press, even after a rebind.
    actions: [Vec<&'static str>; 16],
    /// The game tick each button went down in, and releases held back until
    /// a tick has passed: vanilla samples keys once per tick, so a click
    /// shorter than that (a quick stick click for sprint) would be lost.
    pressed_at: [Option<u64>; 16],
    late_releases: Vec<Button>,
    /// The merged state of the last poll.
    pub(super) state: PadState,
    /// The hardware's buttons at the last poll, for `input-log`'s `pad`
    /// events: the merged state hides which source moved.
    last_hardware: PadState,
    /// The pad drove the game last (the mouse and keyboard hand control back).
    pub(super) in_use: bool,
    /// A key or mouse button was pressed in play since the pad was last touched: the keyboard and
    /// mouse have it, though only moving the mouse takes the pad out of use.
    pub(super) keyboard_took_over: bool,
    /// What the last press while playing came from: the pad splitscreen, turned on, leaves to P1.
    pub(super) played: Played<PadId>,
    pub(super) style: GlyphStyle,
    /// The controller driving this player, or else the first one its own reader sees.
    pub(super) device: Option<Device>,
    /// Controllers that came and went at this game's own reader since the last poll.
    connections: Vec<Connection>,
    /// The right stick's turn still easing out under the cinematic camera.
    look: gamepad::SmoothLook,
    /// Flick stick's last stick angle, while the option is on.
    flick: FlickStick,
    /// The cursor the pad drives in menus.
    pub(super) menu: super::pad_menu::MenuCursor,
    /// The radial menu while its opener is held, and the page it stays on.
    pub(super) radial: radial::RadialMenu,
    /// What the radial menu ran, for `pad status`.
    radial_runs: RadialRuns,
    /// The moments the radial menu's overlay moves from (`radial_overlay::Look`).
    pub(super) radial_look: horizon_client_render::radial_overlay::Look,
    /// The player's skin for the overlay's Emote face, read as it opens.
    radial_face: Option<String>,
    /// The D-pad's quiet after the menu closed on a D-pad opener.
    radial_settle: radial::DpadSettle,
    /// The narrator said the page shown, and the slot selected.
    radial_page_said: bool,
    radial_said: radial::Settle<(usize, usize)>,
    /// A page turn's second tick, when the pages went round an end.
    radial_rumble_due: Option<(Instant, Rumble)>,
    /// The furthest each stick leant (left, right) between the last two polls, from the pad's
    /// own events: a flick out and back between two frames still reaches the radial menu.
    peaks: [[f32; 2]; 2],
    /// What the pad's events passed through since the last poll, from its own reader or
    /// splitscreen's router, and the tap kept from it.
    seen: gamepad::Seen,
    taps_kept: gamepad::Taps,
    /// With Either selecting: the stick that last leant past its select tilt (0 left, 1 right),
    /// and whether each was past it at the last poll.
    radial_either: Option<usize>,
    radial_over: [bool; 2],
    /// While the radial menu is open with Either: each stick has been at rest since the open, so
    /// it may take over. A thumb still on the walking stick can't commit for the other.
    radial_rested: [bool; 2],
    /// The last vibration asked for, for `pad status`.
    last_rumble: Option<(&'static str, gamepad::Pulse)>,
    /// The drop button, while it is held in play.
    held_drop: Option<gamepad::HeldDrop>,
    /// The drop about to happen is the pad's stack form: it has no Control for `drop_whole_stack`.
    /// On a server the drop waits for the tick.
    pub(super) drop_stack: bool,
    /// The gameplay guide's facts and the tick they were read in.
    guide_facts: Option<(u64, horizon_client::gameplay_guide::Facts)>,
    /// The guide's rows as last drawn.
    pub(super) guide_shown: Vec<guide::Shown>,
    /// What the last gameplay tick took from the stick; `None` since a context or a player
    /// change, when the stick starts from rest.
    stick_sample: std::cell::Cell<Option<StickSample>>,
}

/// The movement keys a gameplay tick took from the stick.
#[derive(Clone, Copy)]
struct StickSample {
    keys: [bool; 4],
    /// The stock stick's own, which the next tick keeps within a margin so a stick resting on an
    /// edge doesn't flicker them (`gamepad::eight_direction_keys_held`); a mod's
    /// `ControllerMove` answer has none to keep.
    stock: bool,
}

#[derive(Clone, Copy, PartialEq, Eq)]
struct Context {
    screen: u64,
    focus_navigation: bool,
    focused: bool,
    osk: bool,
    dialog: bool,
    enabled: bool,
}

mod capture;
mod guide;
#[cfg(feature = "controllers")]
mod hardware;
#[cfg(test)]
mod parity_tests;
mod radial_play;
#[cfg(test)]
mod source_tests;
pub(super) use hardware::{PadId, PadRouter};

/// How many of the radial menu's last actions `pad status` lists.
const RADIAL_RUNS_KEPT: usize = 16;

/// What the radial menu ran: how many actions in all, and the last few, last one last.
#[derive(Default)]
struct RadialRuns {
    count: u64,
    last: std::collections::VecDeque<&'static str>,
}
impl RadialRuns {
    fn push(&mut self, action: &'static str) {
        self.count += 1;
        if self.last.len() == RADIAL_RUNS_KEPT {
            self.last.pop_front();
        }
        self.last.push_back(action);
    }
}

/// The volume of a UI button's click (`AbstractButton.playDownSound`).
const UI_CLICK_VOLUME: f32 = 0.25;

/// How long the death screen's confirm ignores cancelling (`ConfirmScreen`).
const DEATH_CONFIRM_WAIT: Duration = Duration::from_secs(1);

/// A controller coming or going, for this player's notice (`pad_connection_notice`).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Connection {
    /// A controller of this glyph family connected.
    Connected(GlyphStyle),
    /// One disconnected; `active`: it was driving this player.
    Disconnected { active: bool },
}

/// What a controller did since the last frame.
#[cfg_attr(not(feature = "controllers"), allow(dead_code))]
pub(in crate::game) enum PadEvent {
    Press(PadId, Button),
    /// Disconnected (out of battery, unplugged, out of range).
    Gone(PadId),
    /// Connected again under the same id (Windows keeps it; macOS gives a new one). On Linux
    /// gilrs gives a new device the slot of a disconnected one of the same model, so there this
    /// can be another controller of that model.
    Back(PadId),
}

/// What the last press while playing (no screen open) came from. Menu clicks and keys, held keys
/// repeating, sticks and presses the game doesn't get (another window's) don't count.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub(super) enum Played<Id> {
    #[default]
    KeyboardMouse,
    /// Which pad; none for the virtual one.
    Pad(Option<Id>),
}

impl<Id: Copy + Eq> Played<Id> {
    /// The pad that plays, whichever was touched since.
    pub(super) fn pad(self) -> Option<Id> {
        match self {
            Played::KeyboardMouse => None,
            Played::Pad(id) => id,
        }
    }

    /// `id` disconnected: back under that id, it may be another.
    pub(super) fn gone(&mut self, id: Id) {
        if self.pad() == Some(id) {
            *self = Played::Pad(None);
        }
    }
}

/// A build without the `controllers` feature (the server build, which must not need libudev): no
/// hardware pads, only `horizon-ctl pad`'s virtual one.
#[cfg(any(not(feature = "controllers"), target_os = "android"))]
mod hardware {
    use super::{super::Game, Pads};
    use horizon_client::gamepad::{PadState, Pulse, Rumble};
    use serde_json::{Value, json};

    impl Pads {
        pub(super) fn read(&mut self) -> PadState {
            #[cfg(target_os = "android")]
            return horizon_client::android_runtime::keypad_state()
                .merge(&horizon_client::android_runtime::gamepad_state());
            #[cfg(not(target_os = "android"))]
            PadState::default()
        }
        pub(in crate::game) fn release_hardware(&mut self) {}
        pub(super) fn active(&self) -> Option<PadId> {
            None
        }
    }

    pub(in crate::game) type PadId = usize;
    #[derive(Default)]
    pub(in crate::game) struct PadRouter {}
    impl PadRouter {
        pub(in crate::game) fn adopt(&mut self, _: &mut Pads) -> Option<PadId> {
            None
        }
        pub(in crate::game) fn hand_back(&mut self, _: &mut Pads, _: Option<PadId>) {}
        pub(in crate::game) fn events(&mut self) -> Vec<super::PadEvent> {
            Vec::new()
        }
        pub(in crate::game) fn device(
            &self,
            _: PadId,
        ) -> Option<horizon_client::controller_ui::Device> {
            None
        }
        pub(in crate::game) fn lend_output(&mut self, _: &mut Pads, _: PadId) {}
        pub(in crate::game) fn reclaim_output(&mut self, _: &mut Pads) {}
        pub(in crate::game) fn play_rumbles(&mut self, _: &mut Pads, _: Option<PadId>, _: bool) {}
        pub(in crate::game) fn play_light(&mut self, _: &mut Pads, _: Option<PadId>) {}
        pub(in crate::game) fn report_status(&self, _: &mut Pads, _: Option<PadId>) {}
        pub(in crate::game) fn uuid(&self, _: PadId) -> [u8; 16] {
            [0; 16]
        }
        pub(in crate::game) fn state(&self, _: PadId) -> PadState {
            PadState::default()
        }
        pub(in crate::game) fn peaks(&self, _: PadId) -> [[f32; 2]; 2] {
            [[0.0; 2]; 2]
        }
        pub(in crate::game) fn seen(&self, _: PadId) -> horizon_client::gamepad::Seen {
            Default::default()
        }
        pub(in crate::game) fn close_output(&mut self) {}
        pub(in crate::game) fn name(&self, _: PadId) -> String {
            String::new()
        }
        pub(in crate::game) fn style(&self, _: PadId) -> horizon_client::gamepad::GlyphStyle {
            horizon_client::gamepad::GlyphStyle::Auto
        }
    }

    impl Game<'_> {
        pub(super) fn pad_output_off(&mut self) {
            #[cfg(target_os = "android")]
            crate::platform::cancel_vibration();
        }
        pub(super) fn pad_output_frame(&mut self) {
            #[cfg(target_os = "android")]
            if !self.settings.controller.vibration {
                crate::platform::cancel_vibration();
            }
        }
        pub(in crate::game) fn pad_close_output(&mut self) {
            self.pad_output_off();
        }
        pub(super) fn pad_vibrate(&mut self, _: Rumble, pulse: Pulse) {
            #[cfg(target_os = "android")]
            crate::platform::vibrate(pulse);
            #[cfg(not(target_os = "android"))]
            let _ = pulse;
        }
        pub(super) fn pad_devices_status(&self) -> Value {
            json!({ "backend": cfg!(target_os = "android"), "controllers": [], "android_native_input": cfg!(target_os = "android") })
        }
    }
}

impl Pads {
    /// The digital buttons the person's pad changed since the last poll.
    pub(super) fn hardware_edges(&mut self, hardware: PadState) -> Vec<(Button, bool)> {
        let edges = Button::ALL
            .into_iter()
            .filter_map(|button| {
                let was = self.last_hardware.held(button);
                let now = hardware.held(button);
                (was != now).then_some((button, now))
            })
            .collect();
        self.last_hardware = hardware;
        edges
    }

    /// A replay's pad button, in place of `pad`'s line.
    pub(super) fn inject_button(&mut self, button: Button, down: bool) {
        self.injected.set(button, down);
    }
    /// Splitscreen: this player's pad state, from `source`. Another pad, or
    /// none: the old one's A going away isn't a release.
    /// `peaks`: the furthest its sticks leant since the last feed (`Pads::peaks`); `seen`: what
    /// its events passed through since then (`Pads::seen`).
    pub(super) fn feed_from(
        &mut self,
        source: Option<PadId>,
        state: PadState,
        peaks: [[f32; 2]; 2],
        seen: gamepad::Seen,
    ) {
        self.peaks = peaks;
        self.seen = seen;
        if self.feed_source != source {
            self.feed_source = source;
            self.seen = gamepad::Seen::broken();
            self.menu.drop_held();
            self.radial.cancel();
        }
        self.feed = Some(state);
    }
    /// The pad the last poll's state came from: splitscreen's for this player, else its own.
    fn source(&self) -> Option<PadId> {
        match self.feed {
            Some(_) => self.feed_source,
            None => self.active(),
        }
    }
    /// The device the controller settings name: a real one, else `horizon-ctl`'s virtual pad.
    pub(super) fn device_or_virtual(&self) -> Option<Device> {
        self.device.clone().or_else(|| {
            self.in_use.then(|| Device {
                name: horizon_client::lang::get_or(
                    "horizon.pad.virtual_controller",
                    "Virtual controller",
                ),
                vendor: None,
                product: None,
            })
        })
    }
    /// A replay ended: let go of everything it held.
    pub(super) fn clear_injected(&mut self) {
        self.menu.drop_held();
        self.radial.cancel();
        self.injected = PadState::default();
    }

    /// Whether a held button's press went to `action`, including releases delayed until the next
    /// simulation tick. What the press reached, not what the button is bound to now: a press the
    /// radial menu swallowed holds nothing, while a sneak held since before the menu opened is
    /// still held through it.
    pub(super) fn holds_action(&self, action: &str) -> bool {
        Button::ALL.into_iter().any(|button| {
            self.actions[button as usize].contains(&action)
                && (self.edges.is_held(button) || self.late_releases.contains(&button))
        })
    }

    /// The active pad is a Nintendo one going by its letters.
    fn by_letter(&self, settings: &gamepad::PadSettings) -> bool {
        settings.by_letter(self.style)
    }
}

impl Game<'_> {
    #[cfg(target_os = "android")]
    pub(super) fn touch_shield_available(&self) -> bool {
        self.held()
            .into_iter()
            .chain(self.offhand.as_ref())
            .any(|s| self.blocks_attacks(s).is_some())
    }
    #[cfg(target_os = "android")]
    pub(super) fn android_inventory_controls(&self) -> bool {
        self.settings.touch.inventory_controls
            && matches!(self.screen, Screen::Inventory | Screen::Creative)
    }
    /// The glyph for what a button does, in this player's glyphs (`ui.options.pad_glyphs`, a
    /// Nintendo pad's letters included): the way gameplay asks for one. None while an action is
    /// unbound.
    pub(super) fn glyph(&self, of: impl Into<GlyphOf>) -> Option<Glyph> {
        Glyph::of(
            of.into(),
            &self.settings.controller,
            self.ui.options.pad_glyphs,
        )
    }

    /// A menu job's glyph in this player's glyphs.
    pub(super) fn menu_glyph(&self, job: MenuJob) -> Glyph {
        Glyph::menu(job, self.ui.options.pad_glyphs)
    }

    fn pad_context(&self) -> Context {
        Context {
            screen: self.key_screen(),
            focus_navigation: self.pad_navigation_mode(),
            focused: self.focused,
            osk: self.pad_keyboard_captures(),
            dialog: self.dialog_open() || self.code_of_conduct.is_some(),
            enabled: self.settings.controller.enabled,
        }
    }

    /// Once per loop iteration: read the pads and act on button changes.
    pub(super) fn poll_pads(&mut self, event_loop: &dyn EventLoopCtl) {
        #[cfg(target_os = "android")]
        if !matches!(self.screen, Screen::Playing | Screen::Options)
            && self.pad.touch.editor.is_some()
        {
            self.pad.touch.cancel_editor();
        }
        #[cfg(target_os = "android")]
        {
            crate::performance::configure_gpu_profile(
                crate::device_runtime::preferences().gpu_profile,
                &crate::backend::game_home(),
            );
            self.pad.touch.inventory_mode = self.android_inventory_controls();
            self.android_virtual_mouse_clicks(event_loop);
            let active = horizon_client::android_runtime::active_input();
            if self.pad.last_input_mode.replace(active).is_some_and(|old| {
                old == horizon_client::android_gamepad::InputMode::KeyboardMouse && old != active
            }) {
                for key in std::mem::take(&mut self.pad.hardware_keys) {
                    self.android_key_up(key);
                }
                horizon_client::android_runtime::clear_keypad();
            }
            if (self.pad_in_menu() && !self.android_inventory_controls())
                || !self.focused
                || (!crate::touch_visible() && !self.settings.keypad.enabled)
            {
                self.pad.touch.clear();
                horizon_client::android_runtime::clear_keypad();
            }
            self.android_custom_events();
        }
        #[cfg(target_os = "android")]
        if self.pad_in_menu() && self.android_inventory_controls() {
            self.pad.touch.clear_world_gesture();
        }
        self.pad.virtual_input = self.pad.injected != PadState::default();
        // Before anything below lets go of the old pad's buttons as its own releases.
        self.pad_source_lost(event_loop);
        let context = self.pad_context();
        if let Some(old) = self.pad.context.filter(|old| *old != context) {
            if old.screen != context.screen {
                self.pad_remember_focus(old.screen);
            }
            self.pad_cancel_inputs(event_loop);
        }
        self.pad.context = Some(context);
        // A registered input source drives in the pad modules' place: they read no pad and act on
        // nothing, as when controllers are off, so a pad's events can't disagree with what the
        // source answers.
        // On Android touch is the pad: controllers being off must not stop
        // its state from reaching gameplay (the same exemption pad_rumble has).
        if (!self.settings.controller.enabled && !cfg!(target_os = "android"))
            || self.input_source.is_some()
        {
            self.pad_output_off();
            self.pad_cancel_inputs(event_loop);
            // The radial menu closed with the pad: its overlay fades out, as for a cancel.
            self.pad
                .radial_look
                .observe(None, std::time::Instant::now());
            self.pad.state = PadState::default();
            self.pad.taps_kept.reset();
            self.pad.in_use = false;
            // The keyboard's menu focus follows its widget all the same.
            if !self.loading_overlay_preview_active() {
                self.pad_menu_frame(event_loop);
            }
            return;
        }
        #[cfg(target_os = "android")]
        {
            crate::platform::poll_gamepad_connections();
            if !self.settings.controller.enabled || !self.focused {
                horizon_client::android_runtime::clear_gamepads();
            }
            self.pad.touch.force_crosshair =
                !crate::touch_visible() || self.settings.keypad.enabled;
        }
        let hardware = match self.pad.feed {
            // A scripted run leaves the person's pad at rest and unread, as the window drops
            // their keys and mouse: a read makes a newly touched pad the active one, which lets
            // go of the run's A held in a menu. A held button lets go as the run starts and is
            // held again after it.
            _ if self.scripted_run() => None,
            Some(state) => Some(state),
            None => Some(self.pad.read()),
        };
        // With a tap that began and ended since the last poll. One from a time the pad wasn't
        // read is none.
        let threshold = self.settings.controller.trigger_threshold;
        let seen = std::mem::take(&mut self.pad.seen);
        let hardware = match hardware {
            Some(live) => self.pad.taps_kept.read(&seen, &live, threshold),
            None => {
                self.pad.taps_kept.reset();
                PadState::default()
            }
        };
        // The read found another pad, or none.
        self.pad_source_lost(event_loop);
        // A Nintendo pad going by its letters is read that way: its own, or the one
        // splitscreen's router feeds this player.
        let hardware = if self.pad.by_letter(&self.settings.controller) {
            hardware.by_letter()
        } else {
            hardware
        };
        // A person's pad, for `input-log` and the repro recording; the virtual
        // pad is an agent's `pad` line and is recorded as that.
        let hardware_edges = self.pad.hardware_edges(hardware);
        let physical_press = hardware_edges.iter().any(|(_, down)| *down);
        for (button, down) in hardware_edges {
            self.note_input(
                super::input_trace::InputOrigin::User,
                super::input_trace::TraceKind::Pad {
                    button: button.name().to_owned(),
                    action: if down { "down" } else { "up" }.to_owned(),
                },
            );
        }
        for change in std::mem::take(&mut self.pad.connections) {
            self.pad_connection_notice(change);
        }
        self.ui.options.pad_glyphs = Glyphs::of(&self.settings.controller, self.pad.style);
        self.ui.options.pad_driving = self.pad.in_use && self.pad_focus_mode();
        // `state` must stay mutable for the desktop stick-deadzone loop below.
        // On Android it is only read before being shadowed by the touch state,
        // so silence that target's `unused_mut` here rather than dropping `mut`.
        #[cfg_attr(target_os = "android", allow(unused_mut))]
        let mut state = hardware.merge(&self.pad.injected);
        for button in std::mem::take(&mut self.pad.taps) {
            self.pad.injected.set(button, false);
        }
        if self.loading_overlay_preview_active() {
            self.pad.state = state;
            self.pad_cancel_inputs(event_loop);
            let edges = self.pad.edges.update(&state, threshold);
            // A press that began here must not act when the underlying screen returns.
            self.pad.edges.cancel();
            if self.pad_focused()
                && edges
                    .into_iter()
                    .any(|(button, down)| down && matches!(button, Button::East | Button::Start))
            {
                self.dismiss_loading_overlay_preview();
            }
            return;
        }
        #[cfg(target_os = "android")]
        let mut state = {
            self.pad.touch.shield_available = self.touch_shield_available();
            // #71: a crouch toggled on land would keep sinking, descending or
            // dismounting once the player swims, flies or rides; there the
            // button holds, so the toggle ends.
            if crate::touch_visible()
                && self.android_touch_descending()
                && self.toggles.drop_pad_toggle(SNEAK)
            {
                self.sync_toggle(SNEAK);
            }
            let mut touch = self.pad.touch.poll_state();
            self.pad.touch_shield = crate::touch_visible()
                && !self.pad_in_menu()
                && self.touch_shield_available()
                && if self.settings.touch.shield_button {
                    self.pad.touch.shield_held()
                } else {
                    self.pad.touch.sneaking || touch.held(Button::RightStick)
                };
            if self.pad.touch_shield {
                touch.triggers[0] = 1.0;
            }
            if let Some(point) = self.pad.touch.aim {
                self.pad.touch_aim = Some(point);
            }
            if self.pad.touch.aim.is_some()
                && self.pad.touch.holding
                && (self.pad.touch.holding_use
                    || self.touch_item_held_use()
                    || self.touch_entity_accepts_use())
            {
                touch.triggers = [1.0, 0.0];
                self.pad.touch.latch_use();
            }
            if let Some(held_use) = self.pad.touch.take_tap() {
                if self.entity_targeted() && self.using.is_none() && self.screen == Screen::Playing
                {
                    // Resolve the entity attack now, never as held LMB. A mob
                    // disappearing before the next tick cannot expose a block.
                    if self.remote.is_some() {
                        self.remote_start_attack();
                    } else {
                        self.attack();
                    }
                } else if !held_use {
                    // Preserve normal block placement and empty-hand interaction.
                    // Items with a use action wait for the long-press instead.
                    touch.triggers[0] = 1.0;
                }
            }
            state.merge(&touch)
        };
        let activity = self.pad.activity.observe(&state, &self.settings.controller);
        for (i, (stick, deadzone)) in [
            (&mut state.left, self.settings.controller.move_deadzone),
            (&mut state.right, self.settings.controller.look_deadzone),
        ]
        .into_iter()
        .enumerate()
        {
            if !self.pad_stick_held(i, *stick, deadzone) {
                self.pad.blocked_sticks[i] = false;
            }
            if self.pad.blocked_sticks[i] || !self.pad_focused() {
                *stick = [0.0; 2];
                self.pad.peaks[i] = [0.0; 2];
            }
        }
        let edges = self.pad.edges.update(&state, threshold);
        if edges.iter().any(|(_, down)| *down) && self.pad_focused() {
            // The pad gets the press only when a physical button went down this poll: a
            // virtual stick merely tilted beside it must not lose the pad, and a virtual
            // button (no physical edge) must not claim it.
            let pad = self.pad.source().filter(|_| physical_press);
            self.pressed_in_play(Played::Pad(pad));
        }
        if activity && self.pad_focused() {
            self.last_input = Instant::now();
            self.pad.in_use = true;
            self.pad.keyboard_took_over = false;
        }
        self.pad.state = state;
        self.pad_radial_frame();
        self.pad_drop_frame();
        self.pad_output_frame();
        let ticking = self.title.is_none() && self.screen == Screen::Playing && !self.pause;
        let mut due = Vec::new();
        for button in std::mem::take(&mut self.pad.late_releases) {
            if !ticking || self.pad.pressed_at[button as usize] != Some(self.ticks) {
                due.push(button);
            } else {
                self.pad.late_releases.push(button);
            }
        }
        // The steps, in order: a press in the same poll as the opener's release, held back or
        // not, gets there first, so B still cancels.
        for step in radial_play::poll_order(due, edges, self.pad_radial_captures()) {
            let (button, down) = match step {
                radial_play::PollStep::Late(button) => {
                    self.pad_button_logged(event_loop, button, false);
                    continue;
                }
                radial_play::PollStep::Edge(button, down) => (button, down),
            };
            self.pad_edge(event_loop, button, down);
            if self.loading_overlay_preview_active() {
                self.pad_cancel_inputs(event_loop);
                return;
            }
            let context = self.pad_context();
            if let Some(old) = self.pad.context.filter(|old| *old != context) {
                if old.screen != context.screen {
                    self.pad_remember_focus(old.screen);
                }
                self.pad_cancel_inputs(event_loop);
                self.pad.context = Some(context);
                break;
            }
        }
        self.pad_menu_frame(event_loop);
        #[cfg(target_os = "android")]
        if state.triggers == [0.0; 2] && self.pad.late_releases.is_empty() {
            self.pad.touch_aim = None;
        }
    }

    fn pad_edge(&mut self, event_loop: &dyn EventLoopCtl, button: Button, down: bool) {
        let ticking = self.title.is_none() && self.screen == Screen::Playing && !self.pause;
        if down {
            // Pressed again before its held-back release went out.
            if let Some(i) = self.pad.late_releases.iter().position(|b| *b == button) {
                self.pad.late_releases.remove(i);
                self.pad_button_logged(event_loop, button, false);
            }
            self.pad.pressed_at[button as usize] = Some(self.ticks);
        } else if ticking && self.pad.pressed_at[button as usize] == Some(self.ticks) {
            self.pad.late_releases.push(button);
            return;
        }
        self.pad_button_logged(event_loop, button, down);
    }

    fn pad_stick_held(&self, stick: usize, axes: [f32; 2], deadzone: f32) -> bool {
        if gamepad::radial(axes, deadzone) != [0.0; 2] {
            return true;
        }
        let hook_active = match stick {
            0 => mod_api::__private::enabled_listened(mod_api::HookId::ControllerMove),
            1 => mod_api::__private::enabled_listened(mod_api::HookId::ControllerLook),
            _ => false,
        };
        hook_active && axes != [0.0; 2]
    }

    /// End held actions and captures before another context receives input.
    fn pad_cancel_inputs(&mut self, event_loop: &dyn EventLoopCtl) {
        // Before the releases below: a cancelled press must not click, a cancelled trigger
        // change the recipe book's category as it comes up, nor a cancelled radial menu
        // commit when its opener comes up.
        self.pad.menu.armed = None;
        self.pad.menu.trigger = None;
        self.pad.radial.cancel();
        self.direct_craft_stop();
        let held_sticks = [
            self.pad_stick_held(
                0,
                self.pad.state.left,
                self.settings.controller.move_deadzone,
            ),
            self.pad_stick_held(
                1,
                self.pad.state.right,
                self.settings.controller.look_deadzone,
            ),
        ];
        for (blocked, held) in self.pad.blocked_sticks.iter_mut().zip(held_sticks) {
            *blocked |= held;
        }
        self.pad.state.left = [0.0; 2];
        self.pad.state.right = [0.0; 2];
        self.pad.stick_sample.set(None);
        self.pad.late_releases.clear();
        for (button, down) in self.pad.edges.cancel() {
            self.pad_button_logged(event_loop, button, down);
        }
        // A short tap may already be up in Edges but still await its simulation tick.
        for button in Button::ALL {
            for action in std::mem::take(&mut self.pad.actions[button as usize]) {
                if let Err(e) = self.pad_action(action, false) {
                    log::warn!("Horizon: releasing controller action {action}: {e}");
                }
            }
        }
        self.pad_cancel_menu(event_loop);
    }

    pub(super) fn pad_yield_input(&mut self, event_loop: &dyn EventLoopCtl) {
        self.pad_keyboard_yields();
        if self.pad.in_use {
            self.pad.in_use = false;
            self.pad_cancel_inputs(event_loop);
        }
    }

    pub(super) fn pad_button_logged(
        &mut self,
        event_loop: &dyn EventLoopCtl,
        button: Button,
        down: bool,
    ) {
        if let Err(e) = self.pad_button(event_loop, button, down) {
            log::warn!("Horizon: controller {}: {e}", button.name());
        }
    }

    /// Input from the pad counts while the window has focus, or always for
    /// the virtual pad (a script can't focus the window).
    fn pad_focused(&self) -> bool {
        self.pad_has_window() || self.pad.virtual_input
    }

    /// The window has focus, or the player lets the pad play without it (Play in Background).
    pub(super) fn pad_has_window(&self) -> bool {
        self.focused || self.settings.controller.play_in_background
    }

    /// Losing focus doesn't pause a game the pad is playing in the background.
    pub(super) fn pad_keeps_playing_unfocused(&self) -> bool {
        self.settings.controller.enabled
            && self.settings.controller.play_in_background
            && self.pad.in_use
    }

    fn pad_button(
        &mut self,
        event_loop: &dyn EventLoopCtl,
        button: Button,
        down: bool,
    ) -> Result<()> {
        if down && !self.pad_focused() {
            return Ok(());
        }
        if !down {
            self.pad_radial_button_up(button);
        }
        // While the radial menu is open its presses are its own, but for the triggers'.
        if down && self.pad_radial_captures() && self.pad_radial_button(button)? {
            return Ok(());
        }
        let playing = !self.pad_in_menu();
        // A thumb rolling off a D-pad opener: its press, and so its release, reach nothing.
        if down && playing && self.pad_radial_settling(button) {
            self.pad.actions[button as usize].clear();
            return Ok(());
        }
        if down && playing && !self.captured && self.focused {
            // Like a click into the window: take the pointer.
            self.capture(true);
        }
        if !playing {
            self.pad_menu_button(event_loop, button, down)?;
            if down {
                return Ok(());
            }
        } else if button == Button::Start && self.settings.controller.actions_of(button).is_empty()
        {
            #[cfg(target_os = "android")]
            if down {
                self.audio.play_button_click();
            }
            return if down { self.pad_back() } else { Ok(()) };
        }
        #[cfg(target_os = "android")]
        if down && playing && button == Button::North {
            self.audio.play_button_click();
        }
        // Releases always reach the mappings, so nothing stays held when a
        // screen opened in between.
        let actions = if down {
            let mut actions = self.settings.controller.actions_of(button);
            // An opener sharing its button (marked in the binds list) has it to
            // itself wherever it can open, and gives it up elsewhere.
            if actions.contains(&gamepad::RADIAL) {
                if self.pad_radial_can_open() {
                    actions = vec![gamepad::RADIAL];
                } else {
                    actions.retain(|action| *action != gamepad::RADIAL);
                }
            }
            self.pad.actions[button as usize] = actions.clone();
            actions
        } else {
            std::mem::take(&mut self.pad.actions[button as usize])
        };
        for action in actions {
            self.pad_action(action, down)?;
        }
        Ok(())
    }

    #[cfg(target_os = "android")]
    pub(super) fn touch_entity_accepts_use(&mut self) -> bool {
        if [
            self.boat_hit().map(|h| h.1),
            self.cart_hit().map(|h| h.1),
            self.armor_stand_hit().map(|h| h.1),
            self.frame_hit().map(|h| h.1),
        ]
        .into_iter()
        .flatten()
        .any(|distance| self.before_block(distance))
        {
            return true;
        }
        self.mob_hit()
            .filter(|(_, distance, _)| self.before_block(*distance))
            .is_some_and(|(i, _, _)| {
                self.remote_mob_takes(i, horizon_client::first_person::Hand::Main)
                    || self.remote_mob_takes(i, horizon_client::first_person::Hand::Off)
            })
    }

    #[cfg(target_os = "android")]
    pub(super) fn touch_context_use(&mut self) -> bool {
        if self.touch_entity_accepts_use()
            || [
                self.boat_hit().map(|h| h.1),
                self.cart_hit().map(|h| h.1),
                self.armor_stand_hit().map(|h| h.1),
                self.frame_hit().map(|h| h.1),
            ]
            .into_iter()
            .flatten()
            .any(|d| self.before_block(d))
        {
            return true;
        }
        let Some(hit) = self.pick() else {
            return false;
        };
        let state = self.world.block(hit.pos[0], hit.pos[1], hit.pos[2]);
        let b = self.res.behaviours();
        let data = b.data(state);
        let p = b.props;
        let table = &b.table;
        use horizon_world::level::classes::Class;
        data.chain.iter().any(|c| match c {
            Class::Door | Class::TrapDoor => {
                data.set_type.as_ref().is_some_and(|s| s.can_open_by_hand)
            }
            Class::Cake | Class::CandleCake => {
                self.creative
                    || self
                        .player
                        .as_ref()
                        .is_some_and(|p| p.health.food.food < 20)
            }
            Class::Composter => table.int(state, p.level) == 8,
            Class::CaveVines | Class::CaveVinesPlant => table.bool(state, p.berries),
            Class::SweetBerryBush => table.int(state, p.age) > 1,
            Class::Repeater | Class::Comparator | Class::DaylightDetector | Class::RedstoneWire => {
                self.mode != horizon_client::command::args::GameMode::Adventure
            }
            Class::FenceGate
            | Class::Button
            | Class::Lever
            | Class::Note
            | Class::Bell
            | Class::FlowerPot
            | Class::DragonEgg
            | Class::AbstractBed
            | Class::RespawnAnchor
            | Class::AbstractFurnace
            | Class::Anvil
            | Class::Barrel
            | Class::Beacon
            | Class::BrewingStand
            | Class::CartographyTable
            | Class::Chest
            | Class::Crafter
            | Class::CraftingTable
            | Class::Dispenser
            | Class::EnchantingTable
            | Class::EnderChest
            | Class::Grindstone
            | Class::Hopper
            | Class::Loom
            | Class::ShulkerBox
            | Class::Sign
            | Class::SmithingTable
            | Class::Stonecutter
            | Class::Lectern => true,
            _ => false,
        })
    }

    /// Touch fly/swim down and dismount are held even when ground sneaking
    /// is toggled. Any water counts, not only the sprint-swim pose: a toggled
    /// crouch there sinks the player (#71).
    fn android_touch_descending(&self) -> bool {
        #[cfg(target_os = "android")]
        {
            self.pad.touch.vertical_movement
                || self.pad.touch.swimming
                || self.pad.touch.mounted
                || self
                    .player
                    .as_ref()
                    .is_some_and(|p| p.fluids.was_touching_water)
        }
        #[cfg(not(target_os = "android"))]
        {
            false
        }
    }

    /// A bound action: a vanilla mapping acts as its default key or mouse
    /// button, like a rebound keyboard key.
    fn pad_action(&mut self, action: &str, down: bool) -> Result<()> {
        let Some(route) = gamepad::route(action) else {
            log::warn!("Horizon: controller action {action} has no handler");
            return Ok(());
        };
        match route {
            Route::Radial => {
                if down {
                    self.pad_radial_open();
                    Ok(())
                } else {
                    self.pad_radial_release()
                }
            }
            Route::HotbarStep { next } => {
                if down {
                    self.hotbar_step(next);
                }
                Ok(())
            }
            #[cfg(target_os = "android")]
            Route::Key(KeyCode::ControlLeft) => {
                self.mapped_key(
                    KeyCode::ControlLeft,
                    down,
                    false,
                    KeyCode::ControlLeft,
                    Source::Pad,
                )?;
                if !down
                    && crate::touch_visible()
                    && self.settings.touch.sprint_toggle
                    && let Some(player) = &mut self.player
                {
                    player.sprinting = false;
                }
                Ok(())
            }
            Route::Sneak
                if self.settings.controller.toggle_sneak
                    && !self.settings.toggle_crouch
                    && !self.android_touch_descending() =>
            {
                // A stick click flips sneaking instead of holding it, as
                // vanilla's toggle crouch does: a screen opening releases it
                // and closing restores it (ToggleKeyMapping).
                if !down {
                    return Ok(());
                }
                let screen_open = self.screen != Screen::Playing || self.title.is_some();
                let was = self.keys.held(Action::Sneak);
                self.toggles.pad_toggle(SNEAK, screen_open);
                self.sync_toggle(SNEAK);
                if !was && self.keys.held(Action::Sneak) {
                    // The pad's latch: a keyboard handoff leaves it.
                    self.keys.press(KeyCode::ShiftLeft, Source::Pad);
                    self.keys.release(&KeyCode::ShiftLeft, Source::Keyboard);
                }
                self.key_pressed(KeyCode::ShiftLeft, KeyCode::ShiftLeft)
            }
            Route::Sneak => self.mapped_key(
                KeyCode::ShiftLeft,
                down,
                false,
                KeyCode::ShiftLeft,
                Source::Pad,
            ),
            Route::Screenshot => {
                if down {
                    self.screenshot_action();
                }
                Ok(())
            }
            Route::SmoothCamera => {
                if down {
                    self.smooth_camera_action();
                }
                Ok(())
            }
            Route::Fullscreen => {
                if down {
                    self.toggle_fullscreen();
                }
                Ok(())
            }
            // KeyboardHandler: F3 alone, let go, shows or hides the debug screen.
            Route::DebugOverlay => {
                if down {
                    self.debug = !self.debug;
                }
                Ok(())
            }
            Route::Held => Ok(()),
            Route::Mouse(button) => {
                let playing = self.title.is_none() && self.screen == Screen::Playing;
                // What the window path tells mods and the click counters. Pick block isn't one
                // they count.
                if playing
                    && matches!(button, MouseButton::Left | MouseButton::Right)
                    && (down || !self.mouse_mapping_held_elsewhere(button, Source::Pad))
                {
                    self.extras_mouse(button, down);
                }
                if !down || playing {
                    self.mouse_mapping(button, down, Source::Pad)?;
                }
                Ok(())
            }
            Route::Key(KeyCode::KeyQ) => {
                self.pad.drop_stack = false;
                self.pad.held_drop = down.then(|| {
                    let delay = self.settings.controller.repeat_delay;
                    gamepad::HeldDrop::new(Instant::now(), Duration::from_secs_f32(delay))
                });
                self.mapped_key(KeyCode::KeyQ, down, false, KeyCode::KeyQ, Source::Pad)
            }
            Route::Key(key) => self.mapped_key(key, down, false, key, Source::Pad),
        }
    }

    /// Each poll: a held drop button, as a held Q's key repeats reach the mapping.
    fn pad_drop_frame(&mut self) {
        if self.pad_in_menu() || self.screen_over_playing() || self.pad_radial_captures() {
            return;
        }
        let interval = Duration::from_secs_f32(self.settings.controller.repeat_interval);
        let step = self
            .pad
            .held_drop
            .as_mut()
            .and_then(|held| held.due(Instant::now(), interval));
        let Some(step) = step else {
            return;
        };
        self.pad.drop_stack = step == gamepad::DropStep::Stack;
        if let Err(e) = self.mapped_key(KeyCode::KeyQ, true, true, KeyCode::KeyQ, Source::Pad) {
            log::warn!("Horizon: controller drop: {e}");
        }
    }

    /// B and Start: what Escape does where the pad is.
    pub(super) fn pad_back(&mut self) -> Result<()> {
        // The death confirm's buttons wait a second, as its Escape does.
        if self
            .ui
            .death_confirm
            .is_some_and(|shown| shown.elapsed() < DEATH_CONFIRM_WAIT)
        {
            return Ok(());
        }
        if self.prompt_open() {
            return self.pad_prompt_back();
        }
        // The options open over the title screen too: they come first, as
        // for the keyboard's Escape.
        if self.screen == Screen::Options {
            return self.options_key(KeyCode::Escape, None);
        }
        if self.title_input_active()
            && let Some(title) = self.title.as_mut()
        {
            title.escape();
            self.save_title_options();
            return Ok(());
        }
        if let Some(editor) = self.active_editor_overlay() {
            if !self.screen_key_pressed(KeyCode::Escape, false) {
                self.editor_input(editor, Some(KeyCode::Escape), None);
            }
            return Ok(());
        }
        // A mod's own screen hears Escape first, as from the keyboard, and may keep it.
        if self.mod_screen().is_some() && self.screen_key_pressed(KeyCode::Escape, false) {
            return Ok(());
        }
        self.key_pressed(KeyCode::Escape, KeyCode::Escape)
    }

    /// The left stick as the move vector, while playing.
    pub(super) fn pad_move(&self) -> Option<[f32; 2]> {
        self.pad_move_vector(self.pad_move_axes()?)
    }

    /// Deadzone and shape of the left stick's move vector: on Android the touch
    /// D-pad uses Java's move vector while the controller and analog touch use the
    /// controller's unless analog movement is off.
    fn pad_move_vector(&self, axes: [f32; 2]) -> Option<[f32; 2]> {
        let deadzone = self.settings.controller.move_deadzone;
        #[cfg(target_os = "android")]
        {
            if horizon_client::android_runtime::active_input()
                == horizon_client::android_gamepad::InputMode::Controller
                || (self.pad.touch.settings.analog_movement
                    && self.pad.touch.settings.mode != horizon_client::touch::Mode::Dpad)
            {
                gamepad::move_vector(axes, deadzone)
            } else {
                gamepad::java_move_vector(axes, deadzone)
            }
        }
        #[cfg(not(target_os = "android"))]
        {
            gamepad::move_vector(axes, deadzone)
        }
    }

    fn pad_move_axes(&self) -> Option<[f32; 2]> {
        let settings = &self.settings.controller;
        // On Android touch is the pad: Controllers being off must not stop the
        // movement stick from reaching gameplay, matching poll_pads and pad_rumble.
        if (!settings.enabled && !cfg!(target_os = "android"))
            || self.pad_in_menu()
            || !self.pad_focused()
            || (self.pad_radial_captures() && self.pad_radial_selects(0))
        {
            return None;
        }
        Some(self.pad.state.left)
    }

    /// Read only at the gameplay movement tick, not when a HUD or tutorial observes keys. The
    /// move vector, the one-tick square-movement opt-out, and the keys a stock stick holds (none
    /// when a mod's `ControllerMove` answered).
    pub(super) fn pad_move_for_tick(&self, external_server: bool) -> super::play_input::TickMove {
        let Some(axes) = self.pad_move_axes() else {
            self.pad.stick_sample.set(None);
            return (None, false, None);
        };
        let deadzone = self.settings.controller.move_deadzone;
        if self.riding.is_none()
            && axes != [0.0; 2]
            && mod_api::__private::enabled_listened(mod_api::HookId::ControllerMove)
            && axes.iter().all(|axis| axis.is_finite())
        {
            let mut movement = None;
            self.native_controller_move(mod_api::__private::ControllerMoveCall {
                axes,
                deadzone,
                frame_seconds: self.frame_ticks / 20.0,
                external_server,
                movement: &mut movement,
            });
            if let Some(movement) = movement
                && let Some(direction) = bounded_move_override(movement.direction)
            {
                self.pad.stick_sample.set(Some(StickSample {
                    keys: horizon_client::sprint::axis_keys(direction),
                    stock: false,
                }));
                return (
                    (direction != [0.0; 2]).then_some(direction),
                    movement.bypass_square_movement,
                    None,
                );
            }
        }
        let stick = self.pad_move_vector(axes);
        let previous = self.pad.stick_sample.get().filter(|sample| sample.stock);
        let keys = stick.map_or([false; 4], |v| {
            gamepad::eight_direction_keys_held(v, previous.map_or([false; 4], |s| s.keys))
        });
        self.pad
            .stick_sample
            .set(Some(StickSample { keys, stock: true }));
        // On a server the stick moves as the keys it holds (`tick.rs`), which a margin keeps
        // steady: the tick gets their heading, whose keys are exactly those.
        let held = stick.map(|_| keys);
        if external_server {
            return (
                gamepad::heading(keys),
                false,
                held.filter(|k| *k != [false; 4]),
            );
        }
        (stick, false, held)
    }

    /// A gameplay tick another context owns (a screen, a loading level): the stick starts from
    /// rest at the next one it plays.
    pub(super) fn pad_stick_rest(&self) {
        self.pad.stick_sample.set(None);
    }

    /// The movement keys the stick holds: those the last gameplay tick moved and sent, none of
    /// them included, or the raw stick's from rest while no tick has read it.
    pub(super) fn pad_movement_keys(&self) -> [bool; 4] {
        if self.pad_move_axes().is_none() {
            return [false; 4];
        }
        match self.pad.stick_sample.get() {
            Some(sample) => sample.keys,
            None => self
                .pad_move()
                .map_or([false; 4], gamepad::eight_direction_keys),
        }
    }
    }

    /// The right stick turns the view, once per frame (`Entity.turn`).
    pub(super) fn pad_look(&mut self, seconds: f32) {
        #[cfg(target_os = "android")]
        {
            let enabled = self.settings.touch.gyroscope
                && !self.pad_in_menu()
                && self.player.is_some()
                && self.pad_focused()
                && crate::touch_visible();
            let rotation = if enabled {
                crate::platform::display_rotation()
            } else {
                0
            };
            let delta = crate::device_runtime::gyro(
                enabled,
                self.settings.touch.gyro_sensitivity,
                rotation,
            );
            if enabled {
                self.tutorial
                    .mouse(f64::from(delta[0]), f64::from(delta[1]));
                self.turn_player(f64::from(delta[0] / 0.15), f64::from(delta[1] / 0.15));
            }
        }
        let settings = &self.settings.controller;
        let axes = self.pad.state.right;
        if !settings.enabled
            || self.pad_in_menu()
            || self.player.is_none()
            || !self.pad_focused()
            || (self.pad_radial_captures() && self.pad_radial_selects(1))
        {
            // Keep the flick's reference point on the stick while a menu or a
            // focus gap holds it, so returning to play is not a fresh flick.
            if settings.flick_stick {
                self.pad.flick.track(axes, settings.look_deadzone);
            }
            return;
        }
        // A long frame (a hitch) must not spin the view.
        let seconds = seconds.min(horizon_client::input_source::LOOK_SECONDS_CAP);
        let scoping = self.camera_type.is_first_person() && self.scoping();
        let mut turn = None;
        if axes != [0.0; 2]
            && mod_api::__private::enabled_listened(mod_api::HookId::ControllerLook)
            && axes.iter().all(|axis| axis.is_finite())
        {
            let input = mod_api::ControllerLookInput::from_game(
                axes,
                settings.look_deadzone,
                settings.look_sensitivity,
                [settings.invert_x, settings.invert_y],
                seconds,
                scoping,
                self.input_is_external_multiplayer(),
            );
            self.native_controller_look(mod_api::__private::ControllerLookCall {
                input: &input,
                turn: &mut turn,
            });
        }
        // A deadzoned stick re-arms the flick even when a mod answered this
        // frame, since that answer bypasses `flick.turn` and its rest path.
        if settings.flick_stick && gamepad::radial(axes, settings.look_deadzone) == [0.0; 2] {
            self.pad.flick.rest();
        }
        let turn = match turn {
            Some([yaw, pitch]) if yaw.is_finite() && pitch.is_finite() => {
                (yaw.clamp(-180.0, 180.0), pitch.clamp(-180.0, 180.0))
            }
            _ if settings.flick_stick => {
                // Flick stick: the stick's angle turns the view at once, and its tilt pitches it.
                self.pad.flick.turn(axes, settings, seconds, scoping)
            }
            _ => {
                self.pad.flick.rest();
                gamepad::look_delta(axes, settings, seconds, scoping)
            }
        };
        // The cinematic camera eases the stick's turn in and out, as it does the mouse's.
        let (yaw, pitch) = self.pad.look.turn(turn, seconds, self.smooth_camera);
        if yaw == 0.0 && pitch == 0.0 {
            return;
        }
        self.look_turn(yaw / 0.15, pitch / 0.15);
    }

    /// Vibrate the active pad, when vibration is on and the pad is the one
    /// playing (a pad lying idle while the mouse plays stays still).
    pub(super) fn pad_rumble(&mut self, rumble: Rumble) {
        let settings = &self.settings.controller;
        if (!settings.enabled && !cfg!(target_os = "android"))
            || !settings.vibration
            || !self.pad.in_use
        {
            return;
        }
        // Bedrock's own switch, off for a player who doesn't want every block to tick. It
        // covers the split's buzz too: both are the same Bedrock-like feedback.
        match rumble {
            Rumble::BlockBroken | Rumble::ItemStackSplit if !settings.block_vibration => return,
            _ => {}
        }
        let Some(pulse) = rumble.pulse() else {
            return;
        };
        self.pad.last_rumble = Some((rumble.name(), pulse));
        self.pad_vibrate(rumble, pulse);
    }

    /// The pad this player played with is gone (disconnected): nothing drives until another is
    /// touched, and its on-screen keyboard closes, the text typed so far kept. It opens again
    /// once a pad is back (`pad_auto_keyboard`). Splitscreen's router says so for its players.
    pub(in crate::game) fn pad_lost(&mut self) {
        self.pad.in_use = false;
        self.pad_keyboard_yields();
    }

    /// `horizon-ctl pad ...`.
    /// A controller came or went with no splitscreen router: say so on this view, in its one
    /// notice. Nothing here decides what the controller drives; a player who turned controllers
    /// off isn't told about them.
    fn pad_connection_notice(&mut self, change: Connection) {
        // The pad that was playing is gone: nothing is driving until another is touched.
        if matches!(change, Connection::Disconnected { active: true }) {
            self.pad_lost();
        }
        if !self.settings.controller.enabled {
            return;
        }
        let split =
            |key: &str| horizon_client::lang::get(&format!("horizon.splitscreen.prompt.{key}"));
        let notice = match change {
            Connection::Connected(family) => Notice::new(
                NoticeId::Connection,
                Priority::Info,
                split("controller_connected"),
                horizon_client::lang::get("horizon.pad.notice.connected.press"),
            )
            // In the new pad's own glyphs, its letters included: pressed, it plays.
            .with_glyph(Glyph::menu(
                MenuJob::Confirm,
                Glyphs::of(&self.settings.controller, family),
            )),
            Connection::Disconnected { active } => Notice::new(
                NoticeId::Connection,
                if active {
                    Priority::Attention
                } else {
                    Priority::Info
                },
                split("controller_disconnected"),
                split("controller_disconnected.hint"),
            ),
        };
        self.split_hud.notice.raise(notice);
    }

    pub(super) fn pad_command(&mut self, words: &[&str]) -> Result<Value> {
        let arg = |i: usize| -> Result<&str> {
            words
                .get(i)
                .copied()
                .ok_or_else(|| format!("usage: {}", HELP[0]).into())
        };
        let number = |i: usize| -> Result<f32> {
            let v: f32 = arg(i)?.parse()?;
            if v.is_finite() {
                Ok(v)
            } else {
                Err("not a number".into())
            }
        };
        match arg(1)? {
            "status" => {
                let s = &self.pad.state;
                let held: Vec<&str> = Button::ALL
                    .into_iter()
                    .filter(|b| self.pad.edges.is_held(*b))
                    .map(Button::name)
                    .collect();
                let mut status = json!({
                    "enabled": self.settings.controller.enabled,
                    "glyphs": self.pad.style.name(),
                    "last_rumble": self.pad.last_rumble.map(|(why, p)| json!({
                        "reason": why, "strong": p.strong, "weak": p.weak,
                        "triggers": p.triggers, "ms": p.millis,
                    })),
                    "in_use": self.pad.in_use,
                    "notice": self.split_hud.notice.showing().map(|(title, body)| {
                        json!({ "title": title, "body": body })
                    }),
                    "prompt": self.split_hud.asks(),
                    "menu": self.pad_menu_status(),
                    "radial": self.pad_radial_status(),
                    "guide": self.pad_guide_status(),
                    "held": held,
                    "left": s.left,
                    "right": s.right,
                    "triggers": s.triggers,
                });
                if let (Some(status), Value::Object(devices)) =
                    (status.as_object_mut(), self.pad_devices_status())
                {
                    status.extend(devices);
                }
                Ok(status)
            }
            "connection" => {
                let change = match arg(2)? {
                    "connected" => Connection::Connected(match words.get(3) {
                        Some(family) => style_named(family)?,
                        None => GlyphStyle::PlayStation,
                    }),
                    "disconnected" => Connection::Disconnected { active: true },
                    other => {
                        return Err(format!(
                            "connection must be connected or disconnected, not {other}"
                        )
                        .into());
                    }
                };
                self.pad.connections.push(change);
                Ok(json!({ "ok": true }))
            }
            // The pad playing poses as this family's: its glyphs, and a Nintendo one's letters.
            "family" => {
                self.pad.style = style_named(arg(2)?)?;
                Ok(json!({ "ok": true }))
            }
            "release" => {
                self.pad.menu.drop_held();
                self.pad.radial.cancel();
                self.pad.injected = PadState::default();
                self.pad.taps.clear();
                Ok(json!({ "ok": true }))
            }
            "stick" => {
                let v = [number(3)?.clamp(-1.0, 1.0), number(4)?.clamp(-1.0, 1.0)];
                match arg(2)? {
                    "left" => self.pad.injected.left = v,
                    "right" => self.pad.injected.right = v,
                    other => return Err(format!("stick must be left or right, not {other}").into()),
                }
                Ok(json!({ "ok": true }))
            }
            "trigger" => {
                let v = number(3)?.clamp(0.0, 1.0);
                match arg(2)? {
                    "left" => self.pad.injected.triggers[0] = v,
                    "right" => self.pad.injected.triggers[1] = v,
                    other => {
                        return Err(format!("trigger must be left or right, not {other}").into());
                    }
                }
                Ok(json!({ "ok": true }))
            }
            name => {
                let button = Button::parse(name)
                    .ok_or_else(|| format!("unknown pad button {name}; {}", HELP[0]))?;
                match arg(2)? {
                    "down" => self.pad.injected.set(button, true),
                    "up" => self.pad.injected.set(button, false),
                    "tap" => {
                        self.pad.injected.set(button, true);
                        self.pad.taps.push(button);
                    }
                    other => {
                        return Err(
                            format!("pad action must be down, up or tap, not {other}").into()
                        );
                    }
                }
                Ok(json!({ "ok": true }))
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::bounded_move_override;

    #[test]
    fn finite_extreme_controller_override_keeps_its_ratio() {
        let [x, y] = bounded_move_override([f32::MAX, f32::MAX / 2.0]).unwrap();
        assert!((x * x + y * y - 1.0).abs() < f32::EPSILON);
        assert_eq!(x, y * 2.0);
    }
}
