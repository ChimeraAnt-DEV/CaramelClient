//! The live half of Rusty mode: a pure frame-rate governor.
//!
//! The planner in `lib.rs` runs once, at launch, and writes the instance's settings. This governor
//! runs while the game is being played. The launcher feeds it a measurement about once a second
//! (average frame rate, the slow-frame rate, the device's thermal level) and it answers with a
//! "shed level" from 0 to 3. The launcher applies the level to the work it owns: its overlay tick
//! rate and its background refresh. A higher level means the launcher steps further out of the
//! game's way.
//!
//! It cannot change the renderer, and it does not claim to: the game's own settings are only read
//! when it loads. What it can do is make sure the launcher is never a cause of a dip, and react
//! within seconds when the device starts to throttle.
//!
//! Hysteresis is the point. A level drops only after the frame rate has been low for a sustained
//! stretch, and is restored only after it has been good for a longer one, so a single hitch cannot
//! flip it back and forth.
//!
//! The same rule is mirrored in `RustyGovernor.java` for builds where this library is absent.

/// Everything the governor remembers between measurements.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct State {
    pub level: i32,
    pub below_since_ms: i64,
    pub above_since_ms: i64,
    pub last_change_ms: i64,
    pub changes: i32,
}

/// One measurement.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Sample {
    /// Average frames per second over the last window. Zero or less means "no reading yet".
    pub fps: i32,
    /// The slow-frame rate: frames per second implied by the 99th-percentile frame time.
    pub low_fps: i32,
    /// 0 nominal, 1 light, 2 warm, 3 throttling.
    pub thermal: i32,
    pub target_fps: i32,
    pub now_ms: i64,
}

/// The answer: the new state, and the cadences the launcher should apply. A negative cadence means
/// "no override".
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Decision {
    pub state: State,
    pub overlay_ms: i64,
    pub background_ms: i64,
    pub reason: &'static str,
}

pub const MAX_LEVEL: i32 = 3;
pub const DROP_SUSTAIN_MS: i64 = 3_000;
pub const RESTORE_SUSTAIN_MS: i64 = 12_000;
pub const MIN_DWELL_MS: i64 = 4_000;

const OVERLAY_MS: [i64; 4] = [-1, 66, 120, 250];
const BACKGROUND_MS: [i64; 4] = [-1, 4_000, 10_000, 30_000];

/// The lowest level a thermal reading allows.
fn thermal_floor(thermal: i32) -> i32 {
    if thermal >= 3 {
        3
    } else if thermal == 2 {
        2
    } else {
        0
    }
}

/// Advances the governor by one measurement.
pub fn step(mut st: State, s: Sample) -> Decision {
    let target = i64::from(s.target_fps.clamp(30, 240));
    st.level = st.level.clamp(0, MAX_LEVEL);
    let mut reason = "steady";

    if s.fps > 0 {
        let fps = i64::from(s.fps);
        let low = i64::from(s.low_fps.max(0));
        // Struggling: the average is well under the target, or the worst frames are very slow.
        let struggling = fps * 100 < target * 85 || low * 100 < target * 50;
        let dwell_ok = st.last_change_ms == 0 || s.now_ms - st.last_change_ms >= MIN_DWELL_MS;

        if struggling {
            st.above_since_ms = 0;
            if st.below_since_ms == 0 {
                st.below_since_ms = s.now_ms;
            }
            if dwell_ok && s.now_ms - st.below_since_ms >= DROP_SUSTAIN_MS && st.level < MAX_LEVEL {
                st.level += 1;
                st.last_change_ms = s.now_ms;
                st.changes += 1;
                // Re-arm: one step per sustain window, not one per sample.
                st.below_since_ms = s.now_ms;
                reason = "sustained low frame rate";
            }
        } else {
            st.below_since_ms = 0;
            if st.above_since_ms == 0 {
                st.above_since_ms = s.now_ms;
            }
            if dwell_ok && s.now_ms - st.above_since_ms >= RESTORE_SUSTAIN_MS && st.level > 0 {
                st.level -= 1;
                st.last_change_ms = s.now_ms;
                st.changes += 1;
                st.above_since_ms = s.now_ms;
                reason = "frame rate recovered";
            }
        }
    }

    // A hot device overrides the frame-rate rule: stepping out of the way early is cheaper than
    // being throttled.
    let floor = thermal_floor(s.thermal);
    if st.level < floor {
        st.level = floor;
        st.last_change_ms = s.now_ms;
        st.changes += 1;
        reason = "device is hot";
    }

    let index = st.level as usize;
    Decision {
        state: st,
        overlay_ms: OVERLAY_MS[index],
        background_ms: BACKGROUND_MS[index],
        reason,
    }
}

fn field(input: &str, key: &str) -> i64 {
    for part in input.split(';') {
        if let Some((k, v)) = part.split_once('=') {
            if k.trim() == key {
                return v.trim().parse::<i64>().unwrap_or(0);
            }
        }
    }
    0
}

fn clamp_i32(value: i64) -> i32 {
    value.clamp(i64::from(i32::MIN), i64::from(i32::MAX)) as i32
}

/// Parses the wire form the launcher sends and runs one step. The answer is the wire form back.
pub fn govern_string(input: &str) -> String {
    let st = State {
        level: clamp_i32(field(input, "level")),
        below_since_ms: field(input, "below"),
        above_since_ms: field(input, "above"),
        last_change_ms: field(input, "last"),
        changes: clamp_i32(field(input, "changes")),
    };
    let sample = Sample {
        fps: clamp_i32(field(input, "fps")),
        low_fps: clamp_i32(field(input, "low")),
        thermal: clamp_i32(field(input, "thermal")),
        target_fps: clamp_i32(field(input, "target")),
        now_ms: field(input, "now"),
    };
    let d = step(st, sample);
    format!(
        "level={};below={};above={};last={};changes={};overlay={};background={};reason={}",
        d.state.level,
        d.state.below_since_ms,
        d.state.above_since_ms,
        d.state.last_change_ms,
        d.state.changes,
        d.overlay_ms,
        d.background_ms,
        d.reason
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample(fps: i32, now_ms: i64) -> Sample {
        Sample { fps, low_fps: fps, thermal: 0, target_fps: 60, now_ms }
    }

    #[test]
    fn a_steady_frame_rate_changes_nothing() {
        let mut st = State::default();
        for t in 1..=20 {
            let d = step(st, sample(60, t * 1000));
            st = d.state;
            assert_eq!(st.level, 0);
        }
    }

    #[test]
    fn one_slow_second_does_not_drop_a_level() {
        let d = step(State::default(), sample(20, 1_000));
        assert_eq!(d.state.level, 0);
    }

    #[test]
    fn a_sustained_dip_drops_one_level_then_waits() {
        let mut st = State::default();
        let mut now = 1_000;
        // Low for several seconds: the first drop happens once the sustain window has passed.
        for _ in 0..4 {
            st = step(st, sample(20, now)).state;
            now += 1_000;
        }
        assert_eq!(st.level, 1);
        // The very next slow second must not drop again: the dwell and the re-armed timer hold it.
        st = step(st, sample(20, now)).state;
        assert_eq!(st.level, 1);
    }

    #[test]
    fn the_level_is_capped() {
        let mut st = State::default();
        let mut now = 1_000;
        for _ in 0..60 {
            st = step(st, sample(10, now)).state;
            now += 1_000;
        }
        assert_eq!(st.level, MAX_LEVEL);
    }

    #[test]
    fn recovery_is_slower_than_the_drop() {
        let mut st = State { level: 2, last_change_ms: 1, ..State::default() };
        let mut now = 10_000;
        for _ in 0..6 {
            st = step(st, sample(60, now)).state;
            now += 1_000;
        }
        assert_eq!(st.level, 2, "six good seconds must not restore a level yet");
        for _ in 0..10 {
            st = step(st, sample(60, now)).state;
            now += 1_000;
        }
        assert!(st.level < 2, "a long good stretch restores a level");
    }

    #[test]
    fn a_hot_device_forces_a_floor() {
        let s = Sample { fps: 60, low_fps: 60, thermal: 3, target_fps: 60, now_ms: 5_000 };
        let d = step(State::default(), s);
        assert_eq!(d.state.level, 3);
        assert_eq!(d.reason, "device is hot");
    }

    #[test]
    fn no_reading_leaves_the_level_alone() {
        let d = step(State { level: 1, ..State::default() }, sample(0, 9_000));
        assert_eq!(d.state.level, 1);
    }

    #[test]
    fn level_zero_clears_the_overrides() {
        let d = step(State::default(), sample(60, 1_000));
        assert_eq!(d.overlay_ms, -1);
        assert_eq!(d.background_ms, -1);
    }

    #[test]
    fn the_wire_round_trips() {
        let out = govern_string("level=0;below=0;above=0;last=0;changes=0;fps=60;low=55;thermal=0;target=60;now=1000");
        assert!(out.starts_with("level=0;"));
        assert!(out.contains("overlay=-1"));
        assert!(out.ends_with("reason=steady"));
    }

    #[test]
    fn garbage_input_is_harmless() {
        let out = govern_string("???");
        assert!(out.starts_with("level=0;"));
    }
}
