//! Compiles Blockbench `.geo.json` geometry into the stage-core [`Cmesh`] (`.caramelcos`).
//!
//! Supports both the array box-UV form (`"uv": [u, v]`) and the per-face object form that Blockbench
//! writes for hand-authored atlases (`"uv": { "up": { "uv": [...], "uv_size": [...] }, ... }`). The
//! result is pre-triangulated quads, one material, and an embedded texture, which is exactly what
//! BerryAPI's runtime loader and the Rust stage both read.

use crate::json::{self, Json};
use stage_core::cosmetics::{name_hash, Bone, Cmesh, Material, Slot, Vertex, VERSION};

/// How to tag the compiled cosmetic.
pub struct CompileOptions {
    pub slot: Slot,
    /// Header flags: bit0 emissive, bit1 double-sided, bit2 translucent.
    pub flags: u8,
}

impl Default for CompileOptions {
    fn default() -> Self {
        CompileOptions { slot: Slot::Hat, flags: 0 }
    }
}

const FACES: [&str; 6] = ["up", "down", "north", "south", "east", "west"];

/// Compiles geometry JSON and a texture into a [`Cmesh`].
pub fn compile(
    geo_json: &str,
    texture: Vec<u8>,
    texture_format: u8,
    opts: &CompileOptions,
) -> Result<Cmesh, String> {
    let root = json::parse(geo_json)?;
    let geoms = root
        .get("minecraft:geometry")
        .ok_or("missing minecraft:geometry")?
        .as_arr()
        .ok_or("minecraft:geometry is not an array")?;
    let geom = geoms.first().ok_or("no geometry entry")?;
    let desc = geom.get("description").ok_or("missing description")?;
    let tw = desc.get("texture_width").and_then(Json::as_f64).unwrap_or(64.0) as u16;
    let th = desc.get("texture_height").and_then(Json::as_f64).unwrap_or(32.0) as u16;
    if tw == 0 || th == 0 {
        return Err("texture_width/height must be positive".to_string());
    }

    let bones_json: Vec<&Json> = geom
        .get("bones")
        .and_then(Json::as_arr)
        .map(|a| a.iter().collect())
        .unwrap_or_default();

    let mut bones: Vec<Bone> = Vec::with_capacity(bones_json.len());
    let mut index: std::collections::HashMap<String, u16> = std::collections::HashMap::new();
    for b in &bones_json {
        let name = b.get("name").and_then(Json::as_str).unwrap_or("");
        let i = bones.len() as u16;
        index.insert(name.to_string(), i);
        bones.push(Bone {
            name_hash: name_hash(name),
            parent: -1,
            pivot: vec3(b.get("pivot")).unwrap_or([0.0; 3]),
            rest_rotation: vec3(b.get("rotation")).unwrap_or([0.0; 3]),
        });
    }
    for (i, b) in bones_json.iter().enumerate() {
        if let Some(parent) = b.get("parent").and_then(Json::as_str) {
            if let Some(pi) = index.get(parent) {
                bones[i].parent = *pi as i16;
            }
        }
    }

    let mut vertices: Vec<Vertex> = Vec::new();
    let mut indices: Vec<u32> = Vec::new();
    for (bi, b) in bones_json.iter().enumerate() {
        if let Some(cubes) = b.get("cubes").and_then(Json::as_arr) {
            for cube in cubes {
                compile_cube(cube, bi as u16, tw, th, &mut vertices, &mut indices)?;
            }
        }
    }
    if vertices.is_empty() {
        return Err("the geometry has no cubes".to_string());
    }

    Ok(Cmesh {
        version: VERSION,
        slot: opts.slot,
        flags: opts.flags,
        bones,
        vertices,
        indices,
        materials: vec![Material { base_color: [255, 255, 255, 255], flags: opts.flags & 0b111 }],
        clips: Vec::new(),
        texture_format,
        texture_width: tw,
        texture_height: th,
        texture,
    })
}

fn compile_cube(
    cube: &Json,
    bone: u16,
    tw: u16,
    th: u16,
    vertices: &mut Vec<Vertex>,
    indices: &mut Vec<u32>,
) -> Result<(), String> {
    let origin = vec3(cube.get("origin")).ok_or("a cube has no origin")?;
    let size = vec3(cube.get("size")).ok_or("a cube has no size")?;
    let uv = cube.get("uv").ok_or("a cube has no uv")?;

    if let Some(arr) = uv.as_f32_vec() {
        if arr.len() >= 2 {
            let (u, v) = (arr[0], arr[1]);
            for face in FACES {
                let (u0, v0, w, h) = box_uv_rect(face, u, v, size);
                push_face(vertices, indices, face_rect(face, origin, size), face_normal(face),
                    u0, v0, w, h, tw, th, bone);
            }
            return Ok(());
        }
    }

    if let Some(faces) = uv.as_obj() {
        for face in FACES {
            if let Some(f) = faces.iter().find(|(k, _)| k == face).map(|(_, v)| v) {
                let rect = f.get("uv").and_then(Json::as_f32_vec).unwrap_or_default();
                let size_uv = f.get("uv_size").and_then(Json::as_f32_vec).unwrap_or_default();
                if rect.len() >= 2 && size_uv.len() >= 2 {
                    push_face(vertices, indices, face_rect(face, origin, size), face_normal(face),
                        rect[0], rect[1], size_uv[0], size_uv[1], tw, th, bone);
                }
            }
        }
        return Ok(());
    }

    Err("cube uv is neither [u,v] nor a per-face object".to_string())
}

#[allow(clippy::too_many_arguments)]
fn push_face(
    vertices: &mut Vec<Vertex>,
    indices: &mut Vec<u32>,
    corners: [[f32; 3]; 4],
    normal: [f32; 3],
    u0: f32,
    v0: f32,
    w: f32,
    h: f32,
    tw: u16,
    th: u16,
    bone: u16,
) {
    let base = vertices.len() as u32;
    let uv = [[u0, v0], [u0 + w, v0], [u0 + w, v0 + h], [u0, v0 + h]];
    for (i, corner) in corners.iter().enumerate() {
        vertices.push(Vertex {
            position: *corner,
            normal,
            uv: [uv[i][0] / tw as f32, uv[i][1] / th as f32],
            bone,
            material: 0,
        });
    }
    indices.extend_from_slice(&[base, base + 1, base + 2, base, base + 2, base + 3]);
}

fn vec3(v: Option<&Json>) -> Option<[f32; 3]> {
    let a = v?.as_f32_vec()?;
    if a.len() >= 3 {
        Some([a[0], a[1], a[2]])
    } else {
        None
    }
}

fn face_normal(face: &str) -> [f32; 3] {
    match face {
        "up" => [0.0, 1.0, 0.0],
        "down" => [0.0, -1.0, 0.0],
        "north" => [0.0, 0.0, -1.0],
        "south" => [0.0, 0.0, 1.0],
        "east" => [1.0, 0.0, 0.0],
        _ => [-1.0, 0.0, 0.0],
    }
}

fn face_rect(face: &str, o: [f32; 3], s: [f32; 3]) -> [[f32; 3]; 4] {
    let (x0, y0, z0) = (o[0], o[1], o[2]);
    let (x1, y1, z1) = (o[0] + s[0], o[1] + s[1], o[2] + s[2]);
    match face {
        "up" => [[x0, y1, z0], [x0, y1, z1], [x1, y1, z1], [x1, y1, z0]],
        "down" => [[x0, y0, z1], [x1, y0, z1], [x1, y0, z0], [x0, y0, z0]],
        "north" => [[x1, y0, z0], [x1, y1, z0], [x0, y1, z0], [x0, y0, z0]],
        "south" => [[x0, y0, z1], [x0, y1, z1], [x1, y1, z1], [x1, y0, z1]],
        "east" => [[x1, y0, z1], [x1, y1, z1], [x1, y1, z0], [x1, y0, z0]],
        _ => [[x0, y0, z0], [x0, y1, z0], [x0, y1, z1], [x0, y0, z1]],
    }
}

/// The standard box unwrap rect `(u, v, w, h)` for a face, in texels.
fn box_uv_rect(face: &str, u: f32, v: f32, s: [f32; 3]) -> (f32, f32, f32, f32) {
    let (sx, sy, sz) = (s[0], s[1], s[2]);
    let d = sz;
    match face {
        "up" => (u + d, v, sx, sz),
        "down" => (u + d + sx, v, sx, sz),
        "west" => (u, v + d, sz, sy),
        "south" => (u + d, v + d, sx, sy),
        "east" => (u + d + sx, v + d, sz, sy),
        _ => (u + d + sx + d, v + d, sx, sy), // north
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const HAT_GEO: &str = r#"{
      "format_version": "1.12.0",
      "minecraft:geometry": [{
        "description": { "identifier": "geometry.pilot_hat", "texture_width": 64, "texture_height": 32 },
        "bones": [
          { "name": "hat", "pivot": [0, 32, 0], "cubes": [
            { "origin": [-5, 31, -5], "size": [10, 3, 10], "uv": [0, 0] }
          ] }
        ]
      }]
    }"#;

    const FACE_UV_GEO: &str = r#"{
      "format_version": "1.12.0",
      "minecraft:geometry": [{
        "description": { "identifier": "geometry.pilot_face_uv", "texture_width": 64, "texture_height": 32 },
        "bones": [
          { "name": "root", "pivot": [0, 0, 0], "cubes": [
            { "origin": [0, 0, 0], "size": [4, 4, 4], "uv": {
              "up": { "uv": [0, 0], "uv_size": [4, 4] },
              "down": { "uv": [4, 0], "uv_size": [4, 4] },
              "north": { "uv": [8, 0], "uv_size": [4, 4] },
              "south": { "uv": [12, 0], "uv_size": [4, 4] },
              "east": { "uv": [16, 0], "uv_size": [4, 4] },
              "west": { "uv": [20, 0], "uv_size": [4, 4] }
            } }
          ] }
        ]
      }]
    }"#;

    #[test]
    fn a_box_uv_cube_becomes_six_quads() {
        let mesh = compile(HAT_GEO, vec![0u8; 16], 0, &CompileOptions::default()).unwrap();
        assert_eq!(mesh.slot, Slot::Hat);
        assert_eq!(mesh.bones.len(), 1);
        assert_eq!(mesh.vertices.len(), 24, "six faces x four corners");
        assert_eq!(mesh.indices.len(), 36, "six faces x two triangles");
        assert_eq!(mesh.texture_width, 64);
        assert_eq!(mesh.texture_height, 32);
        assert!(mesh.vertices.iter().all(|v| v.uv[0] >= 0.0 && v.uv[0] <= 1.0));
    }

    #[test]
    fn a_per_face_uv_cube_becomes_six_quads() {
        let mesh = compile(FACE_UV_GEO, vec![0u8; 8], 0, &CompileOptions::default()).unwrap();
        assert_eq!(mesh.vertices.len(), 24);
        assert_eq!(mesh.indices.len(), 36);
    }

    #[test]
    fn a_compiled_mesh_round_trips_through_the_codec() {
        let mesh = compile(HAT_GEO, vec![1, 2, 3, 4], 0, &CompileOptions::default()).unwrap();
        let bytes = stage_core::cosmetics::encode(&mesh);
        let back = stage_core::cosmetics::decode(&bytes).unwrap();
        assert_eq!(back, mesh);
    }

    #[test]
    fn a_geometry_without_cubes_is_rejected() {
        let empty = r#"{"minecraft:geometry":[{"description":{"texture_width":64,"texture_height":32},"bones":[]}]}"#;
        assert!(compile(empty, vec![], 0, &CompileOptions::default()).is_err());
    }
}
