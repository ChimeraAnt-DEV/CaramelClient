//! Small, dependency-free linear algebra and a critically damped spring.
//!
//! Everything the stage does with motion ultimately funnels through these types, so they are kept
//! exact and side-effect free: a spring that overshoots here reads as a jittery head on screen.

/// A 3-component vector in model space (pixels, +y up, −z behind the character).
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Vec3 {
    pub x: f32,
    pub y: f32,
    pub z: f32,
}

impl Vec3 {
    pub const ZERO: Vec3 = Vec3 { x: 0.0, y: 0.0, z: 0.0 };

    pub fn new(x: f32, y: f32, z: f32) -> Self {
        Vec3 { x, y, z }
    }

    pub fn add(self, o: Vec3) -> Vec3 {
        Vec3::new(self.x + o.x, self.y + o.y, self.z + o.z)
    }

    pub fn sub(self, o: Vec3) -> Vec3 {
        Vec3::new(self.x - o.x, self.y - o.y, self.z - o.z)
    }

    pub fn scale(self, s: f32) -> Vec3 {
        Vec3::new(self.x * s, self.y * s, self.z * s)
    }

    pub fn dot(self, o: Vec3) -> f32 {
        self.x * o.x + self.y * o.y + self.z * o.z
    }

    pub fn cross(self, o: Vec3) -> Vec3 {
        Vec3::new(
            self.y * o.z - self.z * o.y,
            self.z * o.x - self.x * o.z,
            self.x * o.y - self.y * o.x,
        )
    }

    pub fn length(self) -> f32 {
        self.dot(self).sqrt()
    }

    pub fn normalized(self) -> Vec3 {
        let len = self.length();
        if len < 1e-6 || !len.is_finite() {
            Vec3::ZERO
        } else {
            self.scale(1.0 / len)
        }
    }

    pub fn lerp(self, o: Vec3, t: f32) -> Vec3 {
        let t = clamp01(t);
        Vec3::new(
            self.x + (o.x - self.x) * t,
            self.y + (o.y - self.y) * t,
            self.z + (o.z - self.z) * t,
        )
    }

    pub fn is_finite(self) -> bool {
        self.x.is_finite() && self.y.is_finite() && self.z.is_finite()
    }
}

/// Clamp a value into `[0, 1]`.
pub fn clamp01(v: f32) -> f32 {
    if v.is_nan() {
        0.0
    } else if v < 0.0 {
        0.0
    } else if v > 1.0 {
        1.0
    } else {
        v
    }
}

/// Linear interpolation with the same clamp as [`Vec3::lerp`].
pub fn lerp(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * clamp01(t)
}

/// A scalar critically damped spring.
///
/// Uses the closed-form critically damped update rather than a per-step force integral, so it never
/// overshoots and a long frame cannot make it explode — the head snaps to a look target without
/// wobble, which is what "critically damped" is meant to guarantee.
#[derive(Clone, Copy, Debug)]
pub struct Damped {
    pub value: f32,
    pub target: f32,
    pub velocity: f32,
    pub omega: f32,
}

impl Damped {
    pub fn new(omega: f32) -> Self {
        Damped { value: 0.0, target: 0.0, velocity: 0.0, omega: omega.max(0.0001) }
    }

    pub fn step(&mut self, dt: f32) {
        if !dt.is_finite() || dt <= 0.0 {
            return;
        }
        let dt = dt.min(0.1);
        let x = self.value - self.target;
        let e = (-self.omega * dt).exp();
        let temp = (self.velocity + self.omega * x) * dt;
        self.value = self.target + (x + temp) * e;
        self.velocity = (self.velocity - self.omega * temp) * e;
        if !self.value.is_finite() {
            self.value = self.target;
            self.velocity = 0.0;
        }
    }
}

/// A deterministic xorshift32, so a session's blink/fidget/explosion sequence can be replayed exactly
/// in a test without pulling in a random-number crate.
#[derive(Clone, Copy, Debug)]
pub struct Rng {
    state: u32,
}

impl Rng {
    pub fn new(seed: u32) -> Self {
        Rng { state: if seed == 0 { 0x9E37_79B9 } else { seed } }
    }

    pub fn next_u32(&mut self) -> u32 {
        let mut x = self.state;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        self.state = x;
        x
    }

    /// A float in `[0, 1)`.
    pub fn next_f32(&mut self) -> f32 {
        (self.next_u32() >> 8) as f32 / (1u32 << 24) as f32
    }

    /// A float in `[lo, hi)`.
    pub fn range(&mut self, lo: f32, hi: f32) -> f32 {
        lo + (hi - lo) * self.next_f32()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_critically_damped_spring_converges_without_overshoot() {
        let mut s = Damped::new(12.0);
        s.target = 1.0;
        let mut prev = 0.0;
        for _ in 0..600 {
            s.step(1.0 / 60.0);
            assert!(s.value >= prev - 1e-4, "the spring overshot: {} < {}", s.value, prev);
            prev = s.value;
        }
        assert!((s.value - 1.0).abs() < 1e-2, "did not converge: {}", s.value);
    }

    #[test]
    fn a_long_frame_does_not_make_the_spring_explode() {
        let mut s = Damped::new(30.0);
        s.target = 5.0;
        s.step(10.0);
        assert!(s.value.is_finite());
        assert!(s.value <= 5.0 + 1e-3);
    }

    #[test]
    fn the_vectors_are_sane() {
        let a = Vec3::new(1.0, 0.0, 0.0);
        let b = Vec3::new(0.0, 1.0, 0.0);
        assert!((a.cross(b).z - 1.0).abs() < 1e-6);
        assert!((a.normalized().length() - 1.0).abs() < 1e-6);
        assert_eq!(Vec3::ZERO.normalized(), Vec3::ZERO);
    }

    #[test]
    fn the_rng_is_deterministic_and_in_range() {
        let mut a = Rng::new(7);
        let mut b = Rng::new(7);
        for _ in 0..1000 {
            let v = a.range(2.8, 6.2);
            assert!((2.8..6.2).contains(&v));
            assert_eq!(v, b.range(2.8, 6.2));
        }
    }
}
