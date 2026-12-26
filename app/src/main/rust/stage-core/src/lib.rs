//! The CaramelClient character stage core.
//!
//! Pure Rust, no external crates, so it runs both under `cargo test` on the host and inside the
//! Android WebView as `wasm32-unknown-unknown`. It owns everything that is not rendering: the skin
//! eye detection, the idle pose, the blink clock, the head-tap TNT reaction and particles, the cape
//! impulse, and the `.caramelcos` decoder the stage shares with BerryAPI.
//!
//! The [`Stage`] type is the seam the JS bridge drives: feed it a look target and taps, read a
//! [`Frame`] back out.

pub mod blink;
pub mod cape;
pub mod cosmetics;
pub mod hit;
pub mod math;
pub mod particles;
pub mod pose;
pub mod rig;
pub mod skin;
pub mod world_stage;

pub use blink::{BlinkTimer, EyeState};
pub use hit::{Blast, HitReaction, FUSE_SECONDS};
pub use math::Vec3;
pub use particles::Particles;
pub use pose::{IdlePose, IdleRig};
pub use rig::{raycast, Bone, Hit};
pub use world_stage::WorldStage;

use cosmetics::cmesh_codec::Cmesh;

/// Everything a renderer needs for one frame.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Frame {
    pub pose: IdlePose,
    pub eye: EyeState,
    /// Camera-shake amplitude, trauma squared.
    pub shake: f32,
    /// Live debris count after this frame's blast.
    pub debris_alive: usize,
    /// A cape kick to apply to the renderer's own hem spring.
    pub cape_impulse: Vec3,
}

/// The aggregate stage state the JS bridge owns one of.
pub struct Stage {
    rig: IdleRig,
    blink: BlinkTimer,
    hit: HitReaction,
    particles: Particles,
    look_target: Vec3,
    cape_impulse: Vec3,
    eye_rows: Option<(usize, usize)>,
    eyelid: [u8; 4],
    blast_counter: u32,
    last_frame: Frame,
}

impl Default for Stage {
    fn default() -> Self {
        Stage::new(0xC0FFEE)
    }
}

impl Stage {
    pub fn new(seed: u32) -> Self {
        Stage {
            rig: IdleRig::new(seed ^ 0x1111),
            blink: BlinkTimer::new(seed ^ 0x2222),
            hit: HitReaction::new(seed ^ 0x3333),
            particles: Particles::default(),
            look_target: Vec3::ZERO,
            cape_impulse: Vec3::ZERO,
            eye_rows: None,
            eyelid: [0, 0, 0, 0],
            blast_counter: 0,
            last_frame: Frame {
                pose: IdlePose::default(),
                eye: EyeState::Open,
                shake: 0.0,
                debris_alive: 0,
                cape_impulse: Vec3::ZERO,
            },
        }
    }

    /// Replaces the skin; re-detects the eye line and the lid tint.
    pub fn set_skin(&mut self, skin_rgba: &[u8]) {
        self.eye_rows = skin::detect_eye_rows(skin_rgba);
        self.eyelid = self
            .eye_rows
            .map(|(top, _)| skin::eyelid_tint(skin_rgba, top))
            .unwrap_or([0, 0, 0, 0]);
    }

    pub fn eye_rows(&self) -> Option<(usize, usize)> {
        self.eye_rows
    }

    pub fn eyelid(&self) -> [u8; 4] {
        self.eyelid
    }

    /// Sets the head-look target (yaw, pitch in radians, z ignored).
    pub fn look_at(&mut self, yaw: f32, pitch: f32) {
        self.look_target = Vec3::new(yaw, pitch, 0.0);
    }

    /// A tap at a model-space ray. Returns the bone hit, applying a head tap's TNT reaction.
    pub fn tap(&mut self, origin: Vec3, dir: Vec3) -> Option<Bone> {
        let hit = rig::raycast(origin, dir)?;
        if hit.bone == Bone::Head {
            self.hit.tap_head();
        }
        Some(hit.bone)
    }

    /// The head-tap reaction directly, for a HUD button that is not a ray.
    pub fn tap_head(&mut self) {
        self.hit.tap_head();
    }

    /// Advances one frame.
    pub fn update(&mut self, dt: f32) -> Frame {
        if let Some(blast) = self.hit.update(dt) {
            self.blast_counter = self.blast_counter.wrapping_add(1);
            let seed = 0x9E37_79B9 ^ self.blast_counter;
            self.particles = Particles::burst(blast.debris, Vec3::new(0.0, 30.0, 0.0), seed);
            self.cape_impulse = cape::blast_impulse(1.0);
            self.blink.override_for(EyeState::Wince, 0.6);
        }
        self.particles.update(dt);
        // Decay the cape kick so it does not stay applied forever.
        let decay = 1.0 - math::clamp01(dt * 3.0);
        self.cape_impulse = self.cape_impulse.scale(decay);
        if !self.cape_impulse.is_finite() {
            self.cape_impulse = Vec3::ZERO;
        }

        let pose = self.rig.update(dt, self.look_target);
        let eye = self.blink.update(dt);
        let frame = Frame {
            pose,
            eye,
            shake: self.hit.shake(),
            debris_alive: self.particles.alive_count(),
            cape_impulse: self.cape_impulse,
        };
        self.last_frame = frame;
        frame
    }

    /// The most recently produced frame (used by the wasm getters).
    pub fn last(&self) -> Frame {
        self.last_frame
    }

    pub fn is_dizzy(&self) -> bool {
        self.hit.is_dizzy()
    }
}

/// Decodes a `.caramelcos` blob for the stage (thin alias over the codec).
pub fn load_cosmetic(bytes: &[u8]) -> Result<Cmesh, cosmetics::CmeshError> {
    cosmetics::decode(bytes)
}

/// Read-only wasm exports for the WebView's JS glue. Compiled only for the wasm target so the host
/// build stays a plain library with no global mutable state.
#[cfg(target_arch = "wasm32")]
pub mod wasm {
    use super::*;
    use std::sync::{Mutex, OnceLock};

    fn cell() -> &'static Mutex<Stage> {
        static STAGE: OnceLock<Mutex<Stage>> = OnceLock::new();
        STAGE.get_or_init(|| Mutex::new(Stage::new(0xC0FFEE)))
    }

    #[no_mangle]
    pub extern "C" fn stage_init(seed: u32) {
        if let Ok(mut s) = cell().lock() {
            *s = Stage::new(seed);
        }
    }

    #[no_mangle]
    pub extern "C" fn stage_tick(dt: f32) {
        if let Ok(mut s) = cell().lock() {
            s.update(dt);
        }
    }

    #[no_mangle]
    pub extern "C" fn stage_look(yaw: f32, pitch: f32) {
        if let Ok(mut s) = cell().lock() {
            s.look_at(yaw, pitch);
        }
    }

    #[no_mangle]
    pub extern "C" fn stage_tap_head() {
        if let Ok(mut s) = cell().lock() {
            s.tap_head();
        }
    }

    fn read<R>(f: impl FnOnce(&Stage) -> R, default: R) -> R {
        cell().lock().map(|s| f(&s)).unwrap_or(default)
    }

    #[no_mangle]
    pub extern "C" fn stage_eye_state() -> u32 {
        read(|s| s.last().eye as u32, 0)
    }

    #[no_mangle]
    pub extern "C" fn stage_head_yaw() -> f32 {
        read(|s| s.last().pose.head_yaw, 0.0)
    }

    #[no_mangle]
    pub extern "C" fn stage_head_pitch() -> f32 {
        read(|s| s.last().pose.head_pitch, 0.0)
    }

    #[no_mangle]
    pub extern "C" fn stage_body_bob() -> f32 {
        read(|s| s.last().pose.body_bob, 0.0)
    }

    #[no_mangle]
    pub extern "C" fn stage_weight_shift() -> f32 {
        read(|s| s.last().pose.weight_shift, 0.0)
    }

    #[no_mangle]
    pub extern "C" fn stage_arm_sway() -> f32 {
        read(|s| s.last().pose.arm_sway, 0.0)
    }

    #[no_mangle]
    pub extern "C" fn stage_shake() -> f32 {
        read(|s| s.last().shake, 0.0)
    }

    #[no_mangle]
    pub extern "C" fn stage_debris() -> u32 {
        read(|s| s.last().debris_alive as u32, 0)
    }

    #[no_mangle]
    pub extern "C" fn stage_cape_z() -> f32 {
        read(|s| s.last().cape_impulse.z, 0.0)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn stage_skin() -> Vec<u8> {
        let mut skin = vec![0u8; skin::SKIN_W * skin::SKIN_H * 4];
        for i in 0..skin::SKIN_W * skin::SKIN_H {
            skin[i * 4] = 200;
            skin[i * 4 + 1] = 170;
            skin[i * 4 + 2] = 150;
            skin[i * 4 + 3] = 255;
        }
        // Dark eye rows at head-face rows 12 and 13.
        for row in [12usize, 13] {
            for col in 0..8 {
                let i = (row * skin::SKIN_W + 8 + col) * 4;
                skin[i] = 15;
                skin[i + 1] = 15;
                skin[i + 2] = 15;
            }
        }
        skin
    }

    #[test]
    fn setting_a_skin_finds_the_eyes_and_lid() {
        let mut stage = Stage::new(1);
        stage.set_skin(&stage_skin());
        assert_eq!(stage.eye_rows(), Some((12, 13)));
        assert_eq!(&stage.eyelid()[..3], &[200, 170, 150]);
    }

    #[test]
    fn a_head_tap_fuses_then_explodes_into_debris() {
        let mut stage = Stage::new(5);
        let hit = stage.tap(Vec3::new(0.0, 24.0, -20.0), Vec3::new(0.0, 0.0, 1.0));
        assert_eq!(hit, Some(Bone::Head));
        let mut saw_debris = false;
        for _ in 0..240 {
            let f = stage.update(1.0 / 120.0);
            assert!(f.shake.is_finite() && f.pose.head_yaw.is_finite());
            assert!(f.cape_impulse.is_finite());
            if f.debris_alive > 0 {
                saw_debris = true;
            }
        }
        assert!(saw_debris, "the explosion spawned no debris");
    }

    #[test]
    fn a_non_head_tap_does_not_fuse() {
        let mut stage = Stage::new(2);
        let hit = stage.tap(Vec3::new(2.0, 12.0, -20.0), Vec3::new(0.0, 0.0, 1.0));
        assert_eq!(hit, Some(Bone::LegRight));
        for _ in 0..60 {
            let f = stage.update(1.0 / 120.0);
            assert_eq!(f.debris_alive, 0);
        }
    }

    #[test]
    fn the_default_stage_is_stable() {
        let mut stage = Stage::default();
        for _ in 0..1200 {
            let f = stage.update(1.0 / 90.0);
            assert!(f.pose.head_pitch.is_finite());
        }
    }
}
