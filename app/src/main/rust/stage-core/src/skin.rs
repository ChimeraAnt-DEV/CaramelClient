//! The 64x64 Minecraft skin: reading pixels, finding the eyes, and deriving an eyelid tint.
//!
//! Blinking is procedural: the stage does not ship an animation for it, it finds the eye rows on the
//! head's front face and draws a lid from the skin colour just above them. That means a custom skin
//! blinks with its own colours, and a skin whose eyes cannot be located simply does not blink rather
//! than painting a wrong-coloured bar across the face.

pub const SKIN_W: usize = 64;
pub const SKIN_H: usize = 64;

/// The head's front face in the 64x64 layout: 8x8 texels at (8, 8).
pub const HEAD_FRONT_X: usize = 8;
pub const HEAD_FRONT_Y: usize = 8;
pub const HEAD_FACE: usize = 8;

/// One RGBA texel. Out-of-range reads return transparent black.
pub fn texel(skin: &[u8], width: usize, x: i32, y: i32) -> [u8; 4] {
    if x < 0 || y < 0 || width == 0 {
        return [0, 0, 0, 0];
    }
    let i = (y as usize * width + x as usize) * 4;
    if i + 3 < skin.len() {
        [skin[i], skin[i + 1], skin[i + 2], skin[i + 3]]
    } else {
        [0, 0, 0, 0]
    }
}

/// Perceptual luminance in `[0, 1]`, ignoring alpha.
pub fn luminance(px: [u8; 4]) -> f32 {
    (0.299 * px[0] as f32 + 0.587 * px[1] as f32 + 0.114 * px[2] as f32) / 255.0
}

/// The average luminance of a head-face row, or `None` for a fully transparent row.
fn row_luminance(skin: &[u8], row: usize) -> Option<f32> {
    let mut sum = 0.0;
    let mut count = 0;
    for col in 0..HEAD_FACE {
        let px = texel(skin, SKIN_W, (HEAD_FRONT_X + col) as i32, (HEAD_FRONT_Y + row) as i32);
        if px[3] == 0 {
            continue;
        }
        sum += luminance(px);
        count += 1;
    }
    if count == 0 {
        None
    } else {
        Some(sum / count as f32)
    }
}

/// Finds the two darkest consecutive rows of the head's front face — the eye line.
///
/// Returns absolute sheet rows `(top, bottom)` (the eyes are usually rows 12 and 13). `None` when the
/// face is too uniform to identify eyes, which keeps a flat skin from getting a phantom blink.
pub fn detect_eye_rows(skin: &[u8]) -> Option<(usize, usize)> {
    if skin.len() < SKIN_W * SKIN_H * 4 {
        return None;
    }
    // Row 0 is the hairline and row 7 the chin; the eye line sits in the middle band.
    let mut best: Option<(usize, f32)> = None;
    let mut sum = 0.0;
    let mut n = 0;
    for row in 2..HEAD_FACE - 1 {
        if let Some(l) = row_luminance(skin, row) {
            sum += l;
            n += 1;
            let paired = match row_luminance(skin, row + 1) {
                Some(next) => (l + next) * 0.5,
                None => l,
            };
            if best.map_or(true, |(_, b)| paired < b) {
                best = Some((row, paired));
            }
        }
    }
    let (row, paired) = best?;
    let avg = if n == 0 { paired } else { sum / n as f32 };
    // The eyes must be clearly darker than the face's own average, or this is a skin with no eyes.
    if paired > avg * 0.75 {
        return None;
    }
    Some((HEAD_FRONT_Y + row, HEAD_FRONT_Y + row + 1))
}

/// The lid colour: the average of the row just above the eye line, i.e. the skin above the eyes.
pub fn eyelid_tint(skin: &[u8], eye_top_row: usize) -> [u8; 4] {
    let row = eye_top_row.saturating_sub(1);
    let mut r = 0u32;
    let mut g = 0u32;
    let mut b = 0u32;
    let mut a = 0u32;
    let mut count = 0u32;
    for col in 0..HEAD_FACE {
        let px = texel(skin, SKIN_W, (HEAD_FRONT_X + col) as i32, row as i32);
        if px[3] == 0 {
            continue;
        }
        r += px[0] as u32;
        g += px[1] as u32;
        b += px[2] as u32;
        a += px[3] as u32;
        count += 1;
    }
    if count == 0 {
        [0, 0, 0, 0]
    } else {
        [
            (r / count) as u8,
            (g / count) as u8,
            (b / count) as u8,
            (a / count) as u8,
        ]
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A skin with skin-tone pixels everywhere and two clearly dark eye rows.
    fn skin_with_eyes(eye_row: usize) -> Vec<u8> {
        let mut skin = vec![0u8; SKIN_W * SKIN_H * 4];
        for i in 0..SKIN_W * SKIN_H {
            skin[i * 4] = 200;
            skin[i * 4 + 1] = 170;
            skin[i * 4 + 2] = 150;
            skin[i * 4 + 3] = 255;
        }
        for row in [eye_row, eye_row + 1] {
            for col in 0..HEAD_FACE {
                let i = ((HEAD_FRONT_Y + row) * SKIN_W + HEAD_FRONT_X + col) * 4;
                skin[i] = 20;
                skin[i + 1] = 20;
                skin[i + 2] = 20;
            }
        }
        skin
    }

    #[test]
    fn the_eyes_are_found_on_the_head_face() {
        let skin = skin_with_eyes(4); // absolute rows 12 and 13
        let (top, bottom) = detect_eye_rows(&skin).expect("eyes must be found");
        assert_eq!((top, bottom), (12, 13));
    }

    #[test]
    fn a_uniform_skin_has_no_eye_line() {
        let mut skin = vec![0u8; SKIN_W * SKIN_H * 4];
        for i in 0..SKIN_W * SKIN_H {
            skin[i * 4] = 180;
            skin[i * 4 + 1] = 180;
            skin[i * 4 + 2] = 180;
            skin[i * 4 + 3] = 255;
        }
        assert_eq!(detect_eye_rows(&skin), None);
    }

    #[test]
    fn the_lid_is_the_skin_above_the_eyes() {
        let skin = skin_with_eyes(4);
        // Row 11 (one above the eye line) is still skin tone.
        let lid = eyelid_tint(&skin, 12);
        assert_eq!(&lid[..3], &[200, 170, 150]);
    }

    #[test]
    fn a_short_skin_fails_closed() {
        assert_eq!(detect_eye_rows(&[0u8; 8]), None);
        assert_eq!(eyelid_tint(&[], 12), [0, 0, 0, 0]);
    }
}
