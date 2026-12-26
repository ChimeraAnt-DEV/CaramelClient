//! `cos-pack`: compile a Blockbench `.geo.json` + texture into one `.caramelcos` (`CMCS`) file.
//!
//! Usage:
//! ```text
//! cos-pack <input.geo.json> <texture.png> <output.caramelcos> [--slot hat] [--double-sided] [--emissive] [--translucent]
//! ```
//!
//! The output is the exact blob BerryAPI's runtime loader and the Rust character stage read; the
//! texture is embedded whole, so the cosmetic is one self-contained file.

mod geo;
mod json;

use geo::CompileOptions;
use stage_core::cosmetics::Slot;

const PNG_SIGNATURE: [u8; 8] = [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A];

fn main() {
    if let Err(e) = run(std::env::args().skip(1).collect()) {
        eprintln!("cos-pack: {e}");
        std::process::exit(1);
    }
}

fn run(args: Vec<String>) -> Result<(), String> {
    if args.is_empty() || args[0] == "--help" || args[0] == "-h" {
        return Err("usage: cos-pack <input.geo.json> <texture.(png|rgba)> <output.caramelcos> \
[--slot cape|hat|face|wings|back|pet|aura] [--double-sided] [--emissive] [--translucent]"
            .to_string());
    }
    let mut positional = Vec::new();
    let mut opts = CompileOptions::default();
    let mut it = args.into_iter();
    while let Some(a) = it.next() {
        match a.as_str() {
            "--slot" => {
                let s = it.next().ok_or("--slot needs a value")?;
                opts.slot = slot_from_str(&s)?;
            }
            "--double-sided" => opts.flags |= 0b010,
            "--emissive" => opts.flags |= 0b001,
            "--translucent" => opts.flags |= 0b100,
            other if other.starts_with("--") => return Err(format!("unknown flag {other}")),
            other => positional.push(other.to_string()),
        }
    }
    if positional.len() != 3 {
        return Err("expected <input.geo.json> <texture> <output.caramelcos>".to_string());
    }

    let geo_json = std::fs::read_to_string(&positional[0])
        .map_err(|e| format!("reading {}: {e}", positional[0]))?;
    let texture = std::fs::read(&positional[1])
        .map_err(|e| format!("reading {}: {e}", positional[1]))?;
    let texture_format = if texture.starts_with(&PNG_SIGNATURE) { 0 } else { 1 };

    let mesh = geo::compile(&geo_json, texture, texture_format, &opts)?;
    let bytes = stage_core::cosmetics::encode(&mesh);
    std::fs::write(&positional[2], &bytes)
        .map_err(|e| format!("writing {}: {e}", positional[2]))?;
    println!(
        "packed {} ({} bones, {} vertices, {} indices, {} texture bytes) -> {}",
        positional[0],
        mesh.bones.len(),
        mesh.vertices.len(),
        mesh.indices.len(),
        mesh.texture.len(),
        positional[2]
    );
    Ok(())
}

fn slot_from_str(s: &str) -> Result<Slot, String> {
    Ok(match s.to_ascii_lowercase().as_str() {
        "cape" => Slot::Cape,
        "hat" => Slot::Hat,
        "face" => Slot::Face,
        "wings" => Slot::Wings,
        "back" => Slot::Back,
        "pet" => Slot::Pet,
        "aura" => Slot::Aura,
        other => return Err(format!("unknown slot '{other}'")),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_slot_names_cover_the_enum() {
        for s in ["cape", "hat", "face", "wings", "back", "pet", "aura"] {
            assert!(slot_from_str(s).is_ok());
        }
        assert!(slot_from_str("tail").is_err());
    }

    #[test]
    fn a_png_signature_selects_png_and_anything_else_is_raw() {
        let png = [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A];
        assert!(png.starts_with(&PNG_SIGNATURE));
        assert!(![0u8, 1, 2, 3].starts_with(&PNG_SIGNATURE));
    }
}
