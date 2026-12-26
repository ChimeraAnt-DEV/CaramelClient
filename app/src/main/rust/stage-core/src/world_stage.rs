//! The last-played-world stage backdrop, built from the world's `256x144` icon.
//!
//! The icon is all the stage reliably has: a sky colour for the horizon, a ground colour for the
//! floor, and a podium colour matched to the icon's dominant tone so the character appears to stand
//! in the world they last played. When there is no icon (a fresh install), the stage falls back to a
//! named default so it never renders an empty void.

/// The colours the stage backdrop needs, each 0..=255 RGB.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct WorldStage {
    pub horizon: [u8; 3],
    pub ground: [u8; 3],
    pub podium: [u8; 3],
    pub has_icon: bool,
}

/// Broad daylight fallback: a blue sky, a grass floor and a dirt podium.
pub const DEFAULT_HORIZON: [u8; 3] = [120, 170, 220];
pub const DEFAULT_GROUND: [u8; 3] = [80, 110, 70];
pub const DEFAULT_PODIUM: [u8; 3] = [130, 100, 70];

impl WorldStage {
    pub fn default_stage() -> Self {
        WorldStage {
            horizon: DEFAULT_HORIZON,
            ground: DEFAULT_GROUND,
            podium: DEFAULT_PODIUM,
            has_icon: false,
        }
    }

    /// Builds the stage from a world icon in RGBA (256x144), or the default when it is unusable.
    pub fn from_icon(rgba: Option<&[u8]>, width: usize, height: usize) -> Self {
        let (w, h) = (width, height);
        let data = match rgba {
            Some(d) if w > 0 && h > 0 && d.len() >= w * h * 4 => d,
            _ => return Self::default_stage(),
        };
        let band = (h / 5).max(1);
        let horizon = average_rows(data, w, 0, band);
        let ground = average_rows(data, w, h - band, h);
        let podium = dominant(data, w, h);
        WorldStage { horizon, ground, podium, has_icon: true }
    }

    /// A small parallax shift for the skybox as the camera pans, clamped so it never slides off.
    pub fn parallax_offset(&self, camera_x: f32) -> f32 {
        if !camera_x.is_finite() {
            return 0.0;
        }
        (camera_x * -0.15).clamp(-8.0, 8.0)
    }
}

fn average_rows(data: &[u8], w: usize, y0: usize, y1: usize) -> [u8; 3] {
    let mut sum = [0u64; 3];
    let mut n = 0u64;
    for y in y0..y1 {
        for x in 0..w {
            let i = (y * w + x) * 4;
            if i + 3 >= data.len() || data[i + 3] == 0 {
                continue;
            }
            sum[0] += data[i] as u64;
            sum[1] += data[i + 1] as u64;
            sum[2] += data[i + 2] as u64;
            n += 1;
        }
    }
    if n == 0 {
        return [0, 0, 0];
    }
    [(sum[0] / n) as u8, (sum[1] / n) as u8, (sum[2] / n) as u8]
}

/// The average of all opaque pixels, a cheap stand-in for the dominant tone.
fn dominant(data: &[u8], w: usize, h: usize) -> [u8; 3] {
    average_rows(data, w, 0, h)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A 256x144 icon split into a bright top half and a dark bottom half.
    fn gradient_icon() -> Vec<u8> {
        let (w, h) = (256, 144);
        let mut v = vec![0u8; w * h * 4];
        for y in 0..h {
            for x in 0..w {
                let i = (y * w + x) * 4;
                let top = y < h / 2;
                v[i] = if top { 200 } else { 40 };
                v[i + 1] = if top { 220 } else { 60 };
                v[i + 2] = if top { 255 } else { 40 };
                v[i + 3] = 255;
            }
        }
        v
    }

    #[test]
    fn no_icon_falls_back_to_the_default_stage() {
        let s = WorldStage::from_icon(None, 0, 0);
        assert!(!s.has_icon);
        assert_eq!(s.horizon, DEFAULT_HORIZON);
        assert_eq!(WorldStage::from_icon(Some(&[0u8; 4]), 256, 144), WorldStage::default_stage());
    }

    #[test]
    fn an_icon_yields_a_bright_horizon_and_dark_ground() {
        let icon = gradient_icon();
        let s = WorldStage::from_icon(Some(&icon), 256, 144);
        assert!(s.has_icon);
        assert!(s.horizon[2] > s.ground[2], "the sky must be brighter than the ground");
        assert!(s.horizon[1] > s.ground[1]);
    }

    #[test]
    fn the_parallax_is_clamped_and_finite() {
        let s = WorldStage::default_stage();
        assert!(s.parallax_offset(1e9).abs() <= 8.0);
        assert_eq!(s.parallax_offset(f32::NAN), 0.0);
    }
}
