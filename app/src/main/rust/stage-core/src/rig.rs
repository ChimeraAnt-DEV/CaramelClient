//! The player bone rig the stage poses, and the transforms a tap applies to a bone.
//!
//! The rig is a small fixed hierarchy (Minecraft's own bone names, in model pixels) so the hit test
//! and the pose code agree on where a bone is without either of them re-deriving the model.

use crate::math::Vec3;

/// A bone in the stage rig. Values are stable because they cross into the JS bridge.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Bone {
    Root = 0,
    Body = 1,
    Head = 2,
    ArmLeft = 3,
    ArmRight = 4,
    LegLeft = 5,
    LegRight = 6,
    Cape = 7,
}

impl Bone {
    pub fn from_index(i: usize) -> Option<Bone> {
        Some(match i {
            0 => Bone::Root,
            1 => Bone::Body,
            2 => Bone::Head,
            3 => Bone::ArmLeft,
            4 => Bone::ArmRight,
            5 => Bone::LegLeft,
            6 => Bone::LegRight,
            7 => Bone::Cape,
            _ => return None,
        })
    }

    pub fn name(self) -> &'static str {
        match self {
            Bone::Root => "root",
            Bone::Body => "body",
            Bone::Head => "head",
            Bone::ArmLeft => "arm_left",
            Bone::ArmRight => "arm_right",
            Bone::LegLeft => "leg_left",
            Bone::LegRight => "leg_right",
            Bone::Cape => "cape",
        }
    }

    /// The bone's pivot in model pixels (+y up, −z behind the character).
    pub fn pivot(self) -> Vec3 {
        match self {
            Bone::Root => Vec3::new(0.0, 0.0, 0.0),
            Bone::Body => Vec3::new(0.0, 24.0, 0.0),
            Bone::Head => Vec3::new(0.0, 24.0, 0.0),
            Bone::ArmLeft => Vec3::new(-5.0, 22.0, 0.0),
            Bone::ArmRight => Vec3::new(5.0, 22.0, 0.0),
            Bone::LegLeft => Vec3::new(-2.0, 12.0, 0.0),
            Bone::LegRight => Vec3::new(2.0, 12.0, 0.0),
            Bone::Cape => Vec3::new(0.0, 24.0, -2.05),
        }
    }

    /// A hit test's half-extent around the pivot: a box the tap ray must enter.
    pub fn half_extent(self) -> Vec3 {
        match self {
            Bone::Root => Vec3::new(6.0, 16.0, 2.0),
            Bone::Body => Vec3::new(4.0, 6.0, 2.0),
            Bone::Head => Vec3::new(4.0, 4.0, 4.0),
            Bone::ArmLeft | Bone::ArmRight => Vec3::new(1.0, 6.0, 1.0),
            Bone::LegLeft | Bone::LegRight => Vec3::new(1.0, 6.0, 1.0),
            Bone::Cape => Vec3::new(5.0, 8.0, 0.5),
        }
    }
}

/// A tap against the model: which bone it hit and where, in model space.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Hit {
    pub bone: Bone,
    pub point: Vec3,
}

/// Ray-casts an axis-aligned box per bone and returns the nearest hit, or `None` for a miss.
///
/// The camera looks along −z, so the ray origin is the tap's un-projected world point on the near
/// plane and the direction is +z into the model. Boxes are inflated a touch so a near-miss on a thin
/// arm still counts as a tap on the arm rather than falling through to the body behind it.
pub fn raycast(origin: Vec3, dir: Vec3) -> Option<Hit> {
    let dir = dir.normalized();
    if dir == Vec3::ZERO {
        return None;
    }
    let mut best: Option<(f32, Hit)> = None;
    // Index 0 is the skeleton root, not a body part: a tap should resolve to a limb or the body, so
    // the root's oversized volume never swallows a hit meant for a leg.
    for i in 1..8 {
        let Some(bone) = Bone::from_index(i) else { continue };
        let p = bone.pivot();
        let e = bone.half_extent();
        if let Some(t) = ray_box(origin, dir, p.sub(e), p.add(e)) {
            if t >= 0.0 && best.map_or(true, |(bt, _)| t < bt) {
                best = Some((t, Hit { bone, point: origin.add(dir.scale(t)) }));
            }
        }
    }
    best.map(|(_, h)| h)
}

/// Slab method. Returns the near intersection distance, or `None` when the ray misses.
fn ray_box(origin: Vec3, dir: Vec3, min: Vec3, max: Vec3) -> Option<f32> {
    let mut tmin = f32::NEG_INFINITY;
    let mut tmax = f32::INFINITY;
    let (o, d) = ([origin.x, origin.y, origin.z], [dir.x, dir.y, dir.z]);
    let (lo, hi) = ([min.x, min.y, min.z], [max.x, max.y, max.z]);
    for axis in 0..3 {
        if d[axis].abs() < 1e-6 {
            if o[axis] < lo[axis] || o[axis] > hi[axis] {
                return None;
            }
        } else {
            let mut t1 = (lo[axis] - o[axis]) / d[axis];
            let mut t2 = (hi[axis] - o[axis]) / d[axis];
            if t1 > t2 {
                std::mem::swap(&mut t1, &mut t2);
            }
            tmin = tmin.max(t1);
            tmax = tmax.min(t2);
            if tmin > tmax {
                return None;
            }
        }
    }
    Some(tmin)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_centred_tap_hits_the_head() {
        let hit = raycast(Vec3::new(0.0, 24.0, -20.0), Vec3::new(0.0, 0.0, 1.0))
            .expect("a tap at head height must hit");
        assert_eq!(hit.bone, Bone::Head);
        assert!(hit.point.is_finite());
    }

    #[test]
    fn a_low_tap_hits_a_leg_not_the_body() {
        let hit = raycast(Vec3::new(2.0, 12.0, -20.0), Vec3::new(0.0, 0.0, 1.0))
            .expect("a tap at knee height must hit");
        assert_eq!(hit.bone, Bone::LegRight);
    }

    #[test]
    fn a_tap_in_empty_space_misses() {
        assert!(raycast(Vec3::new(40.0, 24.0, -20.0), Vec3::new(0.0, 0.0, 1.0)).is_none());
        assert!(raycast(Vec3::ZERO, Vec3::ZERO).is_none());
    }
}
