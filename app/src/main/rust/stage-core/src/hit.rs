//! The head-tap TNT reaction: a 0.45s fuse, a detonation, camera-shake trauma and rapid-tap dizzy.
//!
//! Timing and counts are pure here so the whole reaction can be replayed in a test without a GPU:
//! the renderer only has to read `trauma()`/`shake()` and spawn the debris the blast reports.

use crate::math::Rng;

/// The fuse length in seconds.
pub const FUSE_SECONDS: f32 = 0.45;
/// The number of taps that, inside the window, escalate to dizzy.
pub const DIZZY_TAPS: u32 = 3;
/// The window in seconds in which taps are counted.
pub const TAP_WINDOW: f32 = 0.9;
/// How long dizzy lasts once triggered.
pub const DIZZY_SECONDS: f32 = 1.2;
const TRAUMA_DECAY: f32 = 1.8;

/// A detonation this frame: how many debris cubes to spawn.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Blast {
    pub debris: u32,
}

/// The reaction state machine.
#[derive(Clone, Debug)]
pub struct HitReaction {
    rng: Rng,
    clock: f32,
    fusing: bool,
    fuse: f32,
    trauma: f32,
    taps: [f32; 3],
    tap_count: usize,
    dizzy_until: f32,
}

impl HitReaction {
    pub fn new(seed: u32) -> Self {
        HitReaction {
            rng: Rng::new(seed),
            clock: 0.0,
            fusing: false,
            fuse: 0.0,
            trauma: 0.0,
            taps: [f32::NEG_INFINITY; 3],
            tap_count: 0,
            dizzy_until: 0.0,
        }
    }

    /// A tap on the head: starts the fuse (if not already lit) and counts toward dizzy.
    pub fn tap_head(&mut self) {
        self.taps[self.tap_count % 3] = self.clock;
        self.tap_count += 1;
        let recent = self.taps.iter().filter(|t| self.clock - **t <= TAP_WINDOW).count();
        if self.tap_count >= DIZZY_TAPS as usize && recent >= DIZZY_TAPS as usize {
            self.dizzy_until = self.clock + DIZZY_SECONDS;
        }
        if !self.fusing {
            self.fusing = true;
            self.fuse = FUSE_SECONDS;
        }
    }

    /// Advances the reaction; returns a [`Blast`] on the frame the fuse burns out.
    pub fn update(&mut self, dt: f32) -> Option<Blast> {
        if !dt.is_finite() || dt <= 0.0 {
            return None;
        }
        self.clock += dt;
        self.trauma = (self.trauma - dt * TRAUMA_DECAY).max(0.0);

        if self.fusing {
            self.fuse -= dt;
            if self.fuse <= 0.0 {
                self.fusing = false;
                self.fuse = 0.0;
                self.trauma = 1.0;
                // 24..=36 cubes, deterministic for the seed.
                let debris = 24 + (self.rng.next_u32() % 13);
                return Some(Blast { debris });
            }
        }
        None
    }

    pub fn trauma(&self) -> f32 {
        self.trauma.clamp(0.0, 1.0)
    }

    /// The camera shake amplitude: trauma squared, so it peaks sharply and fades smoothly.
    pub fn shake(&self) -> f32 {
        let t = self.trauma();
        t * t
    }

    pub fn is_fusing(&self) -> bool {
        self.fusing
    }

    pub fn fuse_remaining(&self) -> f32 {
        self.fuse
    }

    pub fn is_dizzy(&self) -> bool {
        self.clock < self.dizzy_until
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_fuse_lasts_about_the_configured_time_and_spawns_a_bounded_burst() {
        let mut hit = HitReaction::new(4);
        hit.tap_head();
        let mut blast = None;
        let mut t = 0.0;
        while blast.is_none() && t < 2.0 {
            blast = hit.update(1.0 / 120.0);
            t += 1.0 / 120.0;
        }
        let blast = blast.expect("the fuse must detonate");
        assert!((t - FUSE_SECONDS).abs() < 0.03, "fuse fired at {t}");
        assert!((24..=36).contains(&blast.debris), "debris out of range: {}", blast.debris);
    }

    #[test]
    fn trauma_peaks_then_drains_to_zero() {
        let mut hit = HitReaction::new(8);
        hit.tap_head();
        let mut saw_blast = false;
        for _ in 0..120 * 3 {
            if hit.update(1.0 / 120.0).is_some() {
                saw_blast = true;
                assert!(hit.shake() > 0.9, "shake must peak on detonation");
            }
        }
        assert!(saw_blast);
        assert_eq!(hit.trauma(), 0.0, "trauma must drain to zero");
        assert_eq!(hit.shake(), 0.0);
    }

    #[test]
    fn three_rapid_taps_escalate_to_dizzy() {
        let mut hit = HitReaction::new(2);
        hit.tap_head();
        hit.update(0.05);
        hit.tap_head();
        hit.update(0.05);
        hit.tap_head();
        assert!(hit.is_dizzy());
    }

    #[test]
    fn slow_taps_do_not_make_the_character_dizzy() {
        let mut hit = HitReaction::new(2);
        for _ in 0..3 {
            hit.tap_head();
            hit.update(1.5);
        }
        assert!(!hit.is_dizzy() || hit.trauma() == 0.0);
    }
}
