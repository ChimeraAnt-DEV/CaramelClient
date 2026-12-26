//! The layered idle state machine: breathing, a grounded weight shift, occasional fidgets, and a
//! critically damped head-look toward a target.
//!
//! The stage must never look frozen, but it also must not look like it is being puppeted. Everything
//! here is additive small motion around a rest pose, and every target passes through a critically
//! damped spring so a new look target eases in instead of snapping.

use crate::math::{Damped, Rng, Vec3};

/// The pose offsets a renderer applies on top of the rest pose, in model pixels and radians.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct IdlePose {
    pub head_yaw: f32,
    pub head_pitch: f32,
    pub body_bob: f32,
    pub weight_shift: f32,
    pub arm_sway: f32,
}

impl Default for IdlePose {
    fn default() -> Self {
        IdlePose { head_yaw: 0.0, head_pitch: 0.0, body_bob: 0.0, weight_shift: 0.0, arm_sway: 0.0 }
    }
}

/// The idle rig. Feed it a look target each frame; read the pose back out.
#[derive(Clone, Debug)]
pub struct IdleRig {
    clock: f32,
    rng: Rng,
    head_yaw: Damped,
    head_pitch: Damped,
    body_roll: Damped,
    fidget_until: f32,
    next_fidget: f32,
}

/// Amplitude caps, so a pathological target can never swing a bone past believable motion.
const MAX_YAW: f32 = 0.6;
const MAX_PITCH: f32 = 0.4;
const BREATHE_AMP: f32 = 0.6;
const BREATHE_PERIOD: f32 = 3.6;
const SHIFT_PERIOD: f32 = 9.0;

impl IdleRig {
    pub fn new(seed: u32) -> Self {
        let mut rng = Rng::new(seed);
        let next_fidget = rng.range(4.0, 9.0);
        IdleRig {
            clock: 0.0,
            rng,
            head_yaw: Damped::new(9.0),
            head_pitch: Damped::new(9.0),
            body_roll: Damped::new(6.0),
            fidget_until: 0.0,
            next_fidget,
        }
    }

    /// Advances one frame toward a look target (yaw, pitch in radians) and returns the pose.
    pub fn update(&mut self, dt: f32, look: Vec3) -> IdlePose {
        let dt = if dt.is_finite() && dt > 0.0 { dt.min(0.1) } else { 0.0 };
        self.clock += dt;

        let target_yaw = look.x.clamp(-MAX_YAW, MAX_YAW);
        let target_pitch = look.y.clamp(-MAX_PITCH, MAX_PITCH);
        self.head_yaw.target = target_yaw;
        self.head_pitch.target = target_pitch;
        self.head_yaw.step(dt);
        self.head_pitch.step(dt);

        // Breathing rises and falls on the body; it never moves the head, so the face stays put.
        let breathe = (std::f32::consts::TAU * self.clock / BREATHE_PERIOD).sin() * BREATHE_AMP;
        let shift = (std::f32::consts::TAU * self.clock / SHIFT_PERIOD).sin();
        self.body_roll.target = shift * 0.05;
        self.body_roll.step(dt);

        // Occasional fidget: a short arm sway that decays, so the hands are not statues.
        if self.clock >= self.next_fidget && self.fidget_until <= 0.0 {
            self.fidget_until = self.clock + self.rng.range(0.5, 1.0);
            self.next_fidget = self.clock + self.rng.range(4.0, 9.0);
        }
        let arm_sway = if self.clock < self.fidget_until {
            let remaining = (self.fidget_until - self.clock).clamp(0.0, 1.0);
            (self.clock * 18.0).sin() * 0.15 * remaining
        } else {
            0.0
        };

        IdlePose {
            head_yaw: self.head_yaw.value,
            head_pitch: self.head_pitch.value,
            body_bob: breathe,
            weight_shift: self.body_roll.value,
            arm_sway,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_head_eases_to_a_look_target_and_stays_bounded() {
        let mut rig = IdleRig::new(5);
        let mut pose = IdlePose::default();
        for _ in 0..600 {
            pose = rig.update(1.0 / 60.0, Vec3::new(10.0, 10.0, 0.0));
            assert!(pose.head_yaw.abs() <= MAX_YAW + 1e-3);
            assert!(pose.head_pitch.abs() <= MAX_PITCH + 1e-3);
        }
        assert!((pose.head_yaw - MAX_YAW).abs() < 0.05, "yaw did not converge: {}", pose.head_yaw);
    }

    #[test]
    fn every_pose_value_stays_finite() {
        let mut rig = IdleRig::new(11);
        for i in 0..2000 {
            let look = Vec3::new((i as f32).sin() * 5.0, (i as f32 * 0.3).cos(), 0.0);
            let p = rig.update(1.0 / 90.0, look);
            assert!(p.head_yaw.is_finite() && p.head_pitch.is_finite());
            assert!(p.body_bob.is_finite() && p.weight_shift.is_finite() && p.arm_sway.is_finite());
            assert!(p.body_bob.abs() <= BREATHE_AMP + 1e-3);
        }
    }

    #[test]
    fn a_zero_or_negative_dt_does_nothing() {
        let mut rig = IdleRig::new(1);
        let a = rig.update(0.0, Vec3::ZERO);
        let b = rig.update(-1.0, Vec3::ZERO);
        assert_eq!(a, b);
    }
}
