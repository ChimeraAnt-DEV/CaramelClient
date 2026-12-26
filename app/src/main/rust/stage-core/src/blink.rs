//! Procedural blinking: an interval, an occasional double blink, and named overrides.
//!
//! A blink is not an animation the stage ships; it is timing. The interval is randomised in
//! `2.8..=6.2` seconds so a crowd of characters does not blink in lockstep, a small fraction of
//! blinks are doubled, and the `Wide`/`Wince` states are lent to the hit reaction (a TNT blast makes
//! the character wince) without stopping the normal blink clock.

use crate::math::Rng;

/// How the eyes are drawn this frame.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum EyeState {
    Open,
    Wide,
    Wince,
    Closed,
}

/// The blink clock. Deterministic for a given seed, so a test can replay it exactly.
#[derive(Clone, Debug)]
pub struct BlinkTimer {
    rng: Rng,
    clock: f32,
    next_in: f32,
    closed_for: f32,
    double_pending: bool,
    state: EyeState,
    blink_count: u32,
    last_blink_at: f32,
    previous_blink_at: f32,
    override_state: Option<EyeState>,
    override_remaining: f32,
}

/// The shortest and longest blink intervals, in seconds.
pub const BLINK_MIN: f32 = 2.8;
pub const BLINK_MAX: f32 = 6.2;
const CLOSED_SECONDS: f32 = 0.12;
const DOUBLE_BLINK_SECONDS: f32 = 0.10;
const DOUBLE_BLINK_CHANCE: f32 = 0.25;

impl BlinkTimer {
    pub fn new(seed: u32) -> Self {
        let mut rng = Rng::new(seed);
        let next_in = rng.range(BLINK_MIN, BLINK_MAX);
        BlinkTimer {
            rng,
            clock: 0.0,
            next_in,
            closed_for: 0.0,
            double_pending: false,
            state: EyeState::Open,
            blink_count: 0,
            last_blink_at: 0.0,
            previous_blink_at: 0.0,
            override_state: None,
            override_remaining: 0.0,
        }
    }

    /// Advances the clock and returns the eye state to draw.
    pub fn update(&mut self, dt: f32) -> EyeState {
        if dt.is_finite() && dt > 0.0 {
            self.clock += dt;
            if self.override_state.is_some() {
                self.override_remaining -= dt;
                if self.override_remaining <= 0.0 {
                    self.override_state = None;
                }
            }

            if self.closed_for > 0.0 {
                self.closed_for -= dt;
                if self.closed_for <= 0.0 {
                    if self.double_pending {
                        self.double_pending = false;
                        self.closed_for = DOUBLE_BLINK_SECONDS;
                        self.state = EyeState::Closed;
                    } else {
                        self.state = EyeState::Open;
                    }
                } else {
                    self.state = EyeState::Closed;
                }
            } else {
                self.state = EyeState::Open;
                self.next_in -= dt;
                if self.next_in <= 0.0 {
                    self.previous_blink_at = self.last_blink_at;
                    self.last_blink_at = self.clock;
                    self.blink_count += 1;
                    self.closed_for = CLOSED_SECONDS;
                    self.state = EyeState::Closed;
                    self.double_pending = self.rng.next_f32() < DOUBLE_BLINK_CHANCE;
                    self.next_in = self.rng.range(BLINK_MIN, BLINK_MAX);
                }
            }
        }

        self.override_state.unwrap_or(self.state)
    }

    /// Forces `Wide`/`Wince` for `secs`, then returns to the normal blink clock.
    pub fn override_for(&mut self, state: EyeState, secs: f32) {
        if matches!(state, EyeState::Wide | EyeState::Wince) && secs.is_finite() && secs > 0.0 {
            self.override_state = Some(state);
            self.override_remaining = secs;
        }
    }

    pub fn state(&self) -> EyeState {
        self.override_state.unwrap_or(self.state)
    }

    pub fn blink_count(&self) -> u32 {
        self.blink_count
    }

    /// Seconds between the two most recent blink starts (0 before the second blink).
    pub fn last_interval(&self) -> f32 {
        self.last_blink_at - self.previous_blink_at
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn blinks_land_inside_the_configured_window() {
        let mut t = BlinkTimer::new(3);
        let mut last = 0.0f32;
        let mut prev_count = 0;
        let dt = 1.0 / 120.0;
        for _ in 0..120 * 60 {
            t.update(dt);
            if t.blink_count() != prev_count {
                prev_count = t.blink_count();
                if t.blink_count() > 1 {
                    let gap = t.last_blink_at - last;
                    assert!(
                        (BLINK_MIN - 1e-3..=BLINK_MAX + 1e-3).contains(&gap),
                        "blink gap out of window: {gap}"
                    );
                }
                last = t.last_blink_at;
            }
        }
        assert!(t.blink_count() >= 8, "a minute should blink many times: {}", t.blink_count());
    }

    #[test]
    fn the_eyes_close_and_reopen() {
        let mut t = BlinkTimer::new(9);
        let mut ever_closed = false;
        let mut reopened = false;
        for _ in 0..120 * 20 {
            let s = t.update(1.0 / 120.0);
            if s == EyeState::Closed {
                ever_closed = true;
            } else if ever_closed && s == EyeState::Open {
                reopened = true;
                break;
            }
        }
        assert!(ever_closed && reopened, "the blink never completed");
    }

    #[test]
    fn a_wince_override_returns_to_open() {
        let mut t = BlinkTimer::new(1);
        t.override_for(EyeState::Wince, 0.4);
        assert_eq!(t.update(0.01), EyeState::Wince);
        for _ in 0..100 {
            t.update(1.0 / 120.0);
        }
        assert_eq!(t.state(), EyeState::Open);
    }

    #[test]
    fn the_timer_is_deterministic() {
        let mut a = BlinkTimer::new(42);
        let mut b = BlinkTimer::new(42);
        for _ in 0..5000 {
            assert_eq!(a.update(1.0 / 90.0), b.update(1.0 / 90.0));
        }
        assert_eq!(a.blink_count(), b.blink_count());
    }
}
