//! Voxel debris and smoke for the TNT reaction, with a finite, always-terminating physics step.
//!
//! The debris are simple bouncy cubes and the smoke puffs expand and fade. The important guarantee is
//! finiteness: a blast spawns dozens of bodies at once and a single NaN would poison the transform
//! buffer, so positions are re-validated every step and a body that goes non-finite is retired.

use crate::math::{Rng, Vec3};

const GRAVITY: f32 = -22.0;
const RESTITUTION: f32 = 0.45;
const FRICTION: f32 = 0.7;
const FLOOR_Y: f32 = 0.0;

/// One bouncing debris cube.
#[derive(Clone, Copy, Debug)]
pub struct Debris {
    pub pos: Vec3,
    pub vel: Vec3,
    pub life: f32,
    pub max_life: f32,
    pub size: f32,
    pub bounces: u32,
}

/// One expanding smoke puff.
#[derive(Clone, Copy, Debug)]
pub struct Smoke {
    pub pos: Vec3,
    pub radius: f32,
    pub life: f32,
    pub max_life: f32,
}

/// The whole particle field.
#[derive(Clone, Debug, Default)]
pub struct Particles {
    pub debris: Vec<Debris>,
    pub smoke: Vec<Smoke>,
}

impl Particles {
    /// Spawns `count` debris cubes and a handful of smoke puffs around `origin`.
    pub fn burst(count: u32, origin: Vec3, seed: u32) -> Self {
        let mut rng = Rng::new(seed);
        let mut debris = Vec::with_capacity(count as usize);
        for _ in 0..count {
            let dir = Vec3::new(rng.range(-1.0, 1.0), rng.range(0.4, 1.4), rng.range(-1.0, 1.0))
                .normalized();
            let speed = rng.range(6.0, 18.0);
            let max_life = rng.range(1.2, 2.4);
            debris.push(Debris {
                pos: origin,
                vel: dir.scale(speed),
                life: max_life,
                max_life,
                size: rng.range(0.4, 0.9),
                bounces: 0,
            });
        }
        let mut smoke = Vec::with_capacity(8);
        for _ in 0..8 {
            let max_life = rng.range(0.8, 1.6);
            smoke.push(Smoke {
                pos: origin.add(Vec3::new(rng.range(-2.0, 2.0), rng.range(-1.0, 1.0), rng.range(-2.0, 2.0))),
                radius: rng.range(0.6, 1.2),
                life: max_life,
                max_life,
            });
        }
        Particles { debris, smoke }
    }

    /// Advances every body; retires dead or non-finite bodies.
    pub fn update(&mut self, dt: f32) {
        if !dt.is_finite() || dt <= 0.0 {
            return;
        }
        let dt = dt.min(0.05);

        for d in &mut self.debris {
            d.vel.y += GRAVITY * dt;
            d.pos = d.pos.add(d.vel.scale(dt));
            // Floor bounce.
            if d.pos.y < FLOOR_Y {
                d.pos.y = FLOOR_Y;
                if d.vel.y < 0.0 {
                    d.vel.y = -d.vel.y * RESTITUTION;
                    d.vel.x *= FRICTION;
                    d.vel.z *= FRICTION;
                    d.bounces += 1;
                }
            }
            d.life -= dt;
            if !d.pos.is_finite() || !d.vel.is_finite() {
                d.life = 0.0;
            }
        }
        self.debris.retain(|d| d.life > 0.0);

        for s in &mut self.smoke {
            s.life -= dt;
            s.radius += dt * 2.0;
            if !s.pos.is_finite() {
                s.life = 0.0;
            }
        }
        self.smoke.retain(|s| s.life > 0.0);
    }

    pub fn all_finite(&self) -> bool {
        self.debris.iter().all(|d| d.pos.is_finite() && d.vel.is_finite() && d.life.is_finite())
            && self.smoke.iter().all(|s| s.pos.is_finite() && s.radius.is_finite())
    }

    pub fn alive_count(&self) -> usize {
        self.debris.len()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_burst_spawns_the_requested_debris_all_finite() {
        let p = Particles::burst(30, Vec3::new(0.0, 30.0, 0.0), 3);
        assert_eq!(p.alive_count(), 30);
        assert!(p.all_finite());
        assert_eq!(p.smoke.len(), 8);
    }

    #[test]
    fn the_physics_stays_finite_and_eventually_drains() {
        let mut p = Particles::burst(36, Vec3::new(0.0, 32.0, 0.0), 12);
        for _ in 0..10 * 120 {
            p.update(1.0 / 120.0);
            assert!(p.all_finite(), "a particle went non-finite");
        }
        assert_eq!(p.alive_count(), 0, "debris must all expire");
        assert!(p.smoke.is_empty(), "smoke must all expire");
    }

    #[test]
    fn a_falling_cube_bounces_off_the_floor() {
        let mut p = Particles {
            debris: vec![Debris {
                pos: Vec3::new(0.0, 0.2, 0.0),
                vel: Vec3::new(0.0, -5.0, 0.0),
                life: 10.0,
                max_life: 10.0,
                size: 0.5,
                bounces: 0,
            }],
            smoke: Vec::new(),
        };
        let mut bounced = false;
        for _ in 0..120 {
            p.update(1.0 / 120.0);
            if p.debris.iter().any(|d| d.vel.y > 0.0) {
                bounced = true;
                break;
            }
        }
        assert!(bounced, "the cube never bounced");
    }
}
