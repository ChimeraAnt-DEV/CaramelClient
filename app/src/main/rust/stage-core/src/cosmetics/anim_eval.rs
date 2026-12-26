//! Keyframe evaluation for `.caramelcos` clips: wing flaps, hat-tip sway, ear twitches, scarf trails.
//!
//! A clip is a set of per-(bone, channel) keys. Evaluation sorts each channel and linearly
//! interpolates, clamping to the ends so a clip that runs past its last key holds its final pose
//! rather than snapping back to rest.

use super::cmesh_codec::{Clip, Keyframe};

/// One channel's value at a sampled time.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct ChannelValue {
    pub bone: u16,
    /// 0 = rotation, 1 = position.
    pub kind: u8,
    pub value: [f32; 3],
}

/// The clip's length in milliseconds (the last key's time), or 0 for an empty clip.
pub fn duration_ms(clip: &Clip) -> u32 {
    clip.keys.iter().map(|k| k.time_ms).max().unwrap_or(0)
}

/// Evaluates every channel of a clip at `time_ms`.
pub fn evaluate(clip: &Clip, time_ms: u32) -> Vec<ChannelValue> {
    let mut channels: Vec<(u16, u8)> = Vec::new();
    for k in &clip.keys {
        let c = (k.bone, k.kind);
        if !channels.contains(&c) {
            channels.push(c);
        }
    }
    let mut out = Vec::with_capacity(channels.len());
    for (bone, kind) in channels {
        if let Some(value) = sample_channel(clip, bone, kind, time_ms) {
            out.push(ChannelValue { bone, kind, value });
        }
    }
    out
}

fn sample_channel(clip: &Clip, bone: u16, kind: u8, time_ms: u32) -> Option<[f32; 3]> {
    let mut keys: Vec<&Keyframe> =
        clip.keys.iter().filter(|k| k.bone == bone && k.kind == kind).collect();
    if keys.is_empty() {
        return None;
    }
    keys.sort_by_key(|k| k.time_ms);
    if time_ms <= keys[0].time_ms {
        return Some(keys[0].value);
    }
    let last = keys[keys.len() - 1];
    if time_ms >= last.time_ms {
        return Some(last.value);
    }
    for pair in keys.windows(2) {
        let (a, b) = (pair[0], pair[1]);
        if time_ms >= a.time_ms && time_ms <= b.time_ms {
            let span = (b.time_ms - a.time_ms) as f32;
            let t = if span <= 0.0 { 1.0 } else { (time_ms - a.time_ms) as f32 / span };
            return Some([
                a.value[0] + (b.value[0] - a.value[0]) * t,
                a.value[1] + (b.value[1] - a.value[1]) * t,
                a.value[2] + (b.value[2] - a.value[2]) * t,
            ]);
        }
    }
    Some(last.value)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::cosmetics::cmesh_codec::name_hash;

    fn flap() -> Clip {
        Clip {
            name_hash: name_hash("flap"),
            keys: vec![
                Keyframe { time_ms: 0, bone: 1, kind: 0, value: [0.0, 0.0, 0.0] },
                Keyframe { time_ms: 1000, bone: 1, kind: 0, value: [0.0, 0.0, 60.0] },
            ],
        }
    }

    #[test]
    fn a_channel_is_linearly_interpolated() {
        let clip = flap();
        assert_eq!(evaluate(&clip, 0)[0].value, [0.0, 0.0, 0.0]);
        let mid = evaluate(&clip, 500)[0].value;
        assert!((mid[2] - 30.0).abs() < 1e-3, "mid was {mid:?}");
        assert_eq!(evaluate(&clip, 1000)[0].value, [0.0, 0.0, 60.0]);
    }

    #[test]
    fn a_clip_clamps_at_its_ends() {
        let clip = flap();
        assert_eq!(evaluate(&clip, 9_999)[0].value, [0.0, 0.0, 60.0]);
        assert_eq!(duration_ms(&clip), 1000);
    }

    #[test]
    fn channels_are_kept_apart() {
        let clip = Clip {
            name_hash: 0,
            keys: vec![
                Keyframe { time_ms: 0, bone: 1, kind: 0, value: [0.0; 3] },
                Keyframe { time_ms: 100, bone: 1, kind: 1, value: [5.0, 0.0, 0.0] },
            ],
        };
        let out = evaluate(&clip, 50);
        assert_eq!(out.len(), 2);
        let rot = out.iter().find(|c| c.kind == 0).unwrap();
        let pos = out.iter().find(|c| c.kind == 1).unwrap();
        assert_eq!(rot.value, [0.0; 3]);
        assert_eq!(pos.value, [5.0, 0.0, 0.0]);
    }

    #[test]
    fn an_empty_clip_yields_nothing() {
        let clip = Clip { name_hash: 0, keys: Vec::new() };
        assert!(evaluate(&clip, 100).is_empty());
        assert_eq!(duration_ms(&clip), 0);
    }
}
