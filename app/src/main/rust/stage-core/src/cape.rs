//! The cape on the stage: the official `64x32` UV layout and the impulse a blast gives the hem.
//!
//! These rectangles mirror `CapeAtlas` in the launcher so the Java preview and the Rust stage sample
//! the same texels from the same sheet. The impulse is a cartoon-cape kick: an explosion lifts the hem
//! and pushes it back, which the renderer integrates into its own spring.

use crate::math::Vec3;

/// A rectangle of texels in the `64x32` cape sheet.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct UvRect {
    pub x: u32,
    pub y: u32,
    pub w: u32,
    pub h: u32,
}

/// The visible back panel — what a viewer sees from behind the player.
pub const FACE_OUTER: UvRect = UvRect { x: 12, y: 1, w: 10, h: 16 };
/// The panel pressed against the player's back.
pub const FACE_INNER: UvRect = UvRect { x: 1, y: 1, w: 10, h: 16 };
pub const EDGE_LEFT: UvRect = UvRect { x: 0, y: 1, w: 1, h: 16 };
pub const EDGE_RIGHT: UvRect = UvRect { x: 11, y: 1, w: 1, h: 16 };
pub const EDGE_TOP: UvRect = UvRect { x: 1, y: 0, w: 10, h: 1 };
pub const EDGE_BOTTOM: UvRect = UvRect { x: 11, y: 0, w: 10, h: 1 };

/// The six faces in draw order: outer, inner, then the four rim strips.
pub const FACES: [UvRect; 6] = [FACE_OUTER, FACE_INNER, EDGE_TOP, EDGE_BOTTOM, EDGE_LEFT, EDGE_RIGHT];

/// The cape's hinge, flush with the body's back face.
pub const CAPE_Z: f32 = -2.05;

/// A blast's kick to the hem: lifts it (`+y`) and throws it back (`−z`).
pub fn blast_impulse(strength: f32) -> Vec3 {
    let s = if strength.is_finite() { strength.clamp(0.0, 4.0) } else { 0.0 };
    Vec3::new(0.0, s * 2.0, -s * 6.0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_uv_rects_match_the_official_box_layout() {
        assert_eq!(FACE_OUTER, UvRect { x: 12, y: 1, w: 10, h: 16 });
        assert_eq!(FACE_INNER, UvRect { x: 1, y: 1, w: 10, h: 16 });
        assert_eq!(EDGE_LEFT, UvRect { x: 0, y: 1, w: 1, h: 16 });
        assert_eq!(EDGE_RIGHT, UvRect { x: 11, y: 1, w: 1, h: 16 });
        assert_eq!(EDGE_TOP, UvRect { x: 1, y: 0, w: 10, h: 1 });
        assert_eq!(EDGE_BOTTOM, UvRect { x: 11, y: 0, w: 10, h: 1 });
    }

    #[test]
    fn the_rim_strips_join_the_panels() {
        assert_eq!(EDGE_LEFT.x + EDGE_LEFT.w, FACE_INNER.x);
        assert_eq!(FACE_INNER.x + FACE_INNER.w, EDGE_RIGHT.x);
        assert_eq!(EDGE_RIGHT.x + EDGE_RIGHT.w, FACE_OUTER.x);
    }

    #[test]
    fn the_blast_lifts_and_throws_back() {
        let k = blast_impulse(2.0);
        assert!(k.y > 0.0 && k.z < 0.0 && k.is_finite());
        assert_eq!(blast_impulse(f32::NAN), Vec3::ZERO);
    }
}
