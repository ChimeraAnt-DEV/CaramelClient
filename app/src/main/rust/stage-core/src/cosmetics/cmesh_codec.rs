//! The `.caramelcos` binary format (`CMCS`): one self-contained cosmetic.
//!
//! BerryAPI owns the runtime decoder; this is the Rust mirror the launcher stage reads, so a hat or
//! wing pair authored in Blockbench and compiled by `cos-pack` renders identically in-game and on the
//! character stage. The format is deliberately simple and little-endian:
//!
//! ```text
//! header   magic "CMCS", version u16, slot u8, flags u8, bone_count u16, material_count u16,
//!          clip_count u16, texture_format u8, reserved u8, vertex_count u32, index_count u32,
//!          texture_width u16, texture_height u16, texture_len u32
//! bones    name_hash u32, parent i16, pivot [f32;3], rest_rotation [f32;3]
//! vertices position [f32;3], normal [f32;3], uv [f32;2], bone u16, material u16
//! indices  u32 * index_count
//! materials rgba [u8;4], flags u8, reserved [u8;3]
//! clips    name_hash u32, key_count u16, then keys: time_ms u32, bone u16, kind u8, reserved u8,
//!          value [f32;3]
//! texture  texture_len bytes (PNG when texture_format == 0, raw RGBA8 when == 1)
//! ```

pub const MAGIC: [u8; 4] = *b"CMCS";
pub const VERSION: u16 = 1;

const MAX_BONES: usize = 256;
const MAX_MATERIALS: usize = 64;
const MAX_CLIPS: usize = 256;
const MAX_VERTICES: usize = 1_000_000;
const MAX_INDICES: usize = 3_000_000;
const MAX_TEXTURE: usize = 64 * 1024 * 1024;

/// Which slot a cosmetic occupies.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Slot {
    Cape = 0,
    Hat = 1,
    Face = 2,
    Wings = 3,
    Back = 4,
    Pet = 5,
    Aura = 6,
}

impl Slot {
    pub fn from_u8(v: u8) -> Option<Slot> {
        Some(match v {
            0 => Slot::Cape,
            1 => Slot::Hat,
            2 => Slot::Face,
            3 => Slot::Wings,
            4 => Slot::Back,
            5 => Slot::Pet,
            6 => Slot::Aura,
            _ => return None,
        })
    }
}

/// A stable FNV-1a 32-bit hash of a bone or clip name, so the format carries identifiers without
/// strings and BerryAPI's C++ loader can reproduce the same value for the same name.
pub fn name_hash(name: &str) -> u32 {
    let mut h: u32 = 0x811C_9DC5;
    for b in name.bytes() {
        h ^= b as u32;
        h = h.wrapping_mul(0x0100_0193);
    }
    h
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Bone {
    pub name_hash: u32,
    pub parent: i16,
    pub pivot: [f32; 3],
    pub rest_rotation: [f32; 3],
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Vertex {
    pub position: [f32; 3],
    pub normal: [f32; 3],
    pub uv: [f32; 2],
    pub bone: u16,
    pub material: u16,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Material {
    pub base_color: [u8; 4],
    /// bit0 emissive, bit1 double-sided, bit2 alpha-cutout.
    pub flags: u8,
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Keyframe {
    pub time_ms: u32,
    pub bone: u16,
    /// 0 = rotation, 1 = position.
    pub kind: u8,
    pub value: [f32; 3],
}

#[derive(Clone, Debug, PartialEq)]
pub struct Clip {
    pub name_hash: u32,
    pub keys: Vec<Keyframe>,
}

/// A fully decoded cosmetic.
#[derive(Clone, Debug, PartialEq)]
pub struct Cmesh {
    pub version: u16,
    pub slot: Slot,
    pub flags: u8,
    pub bones: Vec<Bone>,
    pub vertices: Vec<Vertex>,
    pub indices: Vec<u32>,
    pub materials: Vec<Material>,
    pub clips: Vec<Clip>,
    pub texture_format: u8,
    pub texture_width: u16,
    pub texture_height: u16,
    pub texture: Vec<u8>,
}

impl Cmesh {
    pub fn has_emissive(&self) -> bool {
        self.flags & 0b001 != 0
    }
    pub fn is_double_sided(&self) -> bool {
        self.flags & 0b010 != 0
    }
    pub fn is_translucent(&self) -> bool {
        self.flags & 0b100 != 0
    }
    pub fn bone_by_name(&self, name: &str) -> Option<u16> {
        let h = name_hash(name);
        self.bones.iter().position(|b| b.name_hash == h).map(|i| i as u16)
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum CmeshError {
    BadMagic,
    UnsupportedVersion(u16),
    Truncated,
    BadSlot(u8),
    TooManyCounts,
    NonFinite,
    Trailing,
}

struct Reader<'a> {
    data: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    fn new(data: &'a [u8]) -> Self {
        Reader { data, pos: 0 }
    }
    fn take(&mut self, n: usize) -> Result<&'a [u8], CmeshError> {
        if self.pos + n > self.data.len() {
            return Err(CmeshError::Truncated);
        }
        let s = &self.data[self.pos..self.pos + n];
        self.pos += n;
        Ok(s)
    }
    fn u8(&mut self) -> Result<u8, CmeshError> {
        Ok(self.take(1)?[0])
    }
    fn u16(&mut self) -> Result<u16, CmeshError> {
        let b = self.take(2)?;
        Ok(u16::from_le_bytes([b[0], b[1]]))
    }
    fn i16(&mut self) -> Result<i16, CmeshError> {
        Ok(self.u16()? as i16)
    }
    fn u32(&mut self) -> Result<u32, CmeshError> {
        let b = self.take(4)?;
        Ok(u32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }
    fn f32(&mut self) -> Result<f32, CmeshError> {
        let v = f32::from_le_bytes(self.take(4)?.try_into().unwrap());
        if !v.is_finite() {
            return Err(CmeshError::NonFinite);
        }
        Ok(v)
    }
    fn vec2(&mut self) -> Result<[f32; 2], CmeshError> {
        Ok([self.f32()?, self.f32()?])
    }
    fn vec3(&mut self) -> Result<[f32; 3], CmeshError> {
        Ok([self.f32()?, self.f32()?, self.f32()?])
    }
}

/// Decodes a `.caramelcos` blob, validating every count and length before trusting it.
pub fn decode(data: &[u8]) -> Result<Cmesh, CmeshError> {
    let mut r = Reader::new(data);
    let magic = r.take(4)?;
    if magic != MAGIC {
        return Err(CmeshError::BadMagic);
    }
    let version = r.u16()?;
    if version != VERSION {
        return Err(CmeshError::UnsupportedVersion(version));
    }
    let slot_raw = r.u8()?;
    let slot = Slot::from_u8(slot_raw).ok_or(CmeshError::BadSlot(slot_raw))?;
    let flags = r.u8()?;
    let bone_count = r.u16()? as usize;
    let material_count = r.u16()? as usize;
    let clip_count = r.u16()? as usize;
    let texture_format = r.u8()?;
    let _reserved = r.u8()?;
    let vertex_count = r.u32()? as usize;
    let index_count = r.u32()? as usize;
    let texture_width = r.u16()?;
    let texture_height = r.u16()?;
    let texture_len = r.u32()? as usize;

    if bone_count > MAX_BONES
        || material_count > MAX_MATERIALS
        || clip_count > MAX_CLIPS
        || vertex_count > MAX_VERTICES
        || index_count > MAX_INDICES
        || texture_len > MAX_TEXTURE
    {
        return Err(CmeshError::TooManyCounts);
    }

    let mut bones = Vec::with_capacity(bone_count);
    for _ in 0..bone_count {
        bones.push(Bone {
            name_hash: r.u32()?,
            parent: r.i16()?,
            pivot: r.vec3()?,
            rest_rotation: r.vec3()?,
        });
    }

    let mut vertices = Vec::with_capacity(vertex_count);
    for _ in 0..vertex_count {
        vertices.push(Vertex {
            position: r.vec3()?,
            normal: r.vec3()?,
            uv: r.vec2()?,
            bone: r.u16()?,
            material: r.u16()?,
        });
    }

    let mut indices = Vec::with_capacity(index_count);
    for _ in 0..index_count {
        indices.push(r.u32()?);
    }

    let mut materials = Vec::with_capacity(material_count);
    for _ in 0..material_count {
        let b = r.take(4)?;
        materials.push(Material {
            base_color: [b[0], b[1], b[2], b[3]],
            flags: {
                let f = r.u8()?;
                let _pad = r.take(3)?;
                f
            },
        });
    }

    let mut clips = Vec::with_capacity(clip_count);
    for _ in 0..clip_count {
        let name_hash = r.u32()?;
        let key_count = r.u16()? as usize;
        if key_count > 65_535 {
            return Err(CmeshError::TooManyCounts);
        }
        let mut keys = Vec::with_capacity(key_count);
        for _ in 0..key_count {
            keys.push(Keyframe {
                time_ms: r.u32()?,
                bone: r.u16()?,
                kind: {
                    let k = r.u8()?;
                    let _pad = r.u8()?;
                    k
                },
                value: r.vec3()?,
            });
        }
        clips.push(Clip { name_hash, keys });
    }

    let texture = r.take(texture_len)?.to_vec();
    if r.pos != data.len() {
        return Err(CmeshError::Trailing);
    }

    Ok(Cmesh {
        version,
        slot,
        flags,
        bones,
        vertices,
        indices,
        materials,
        clips,
        texture_format,
        texture_width,
        texture_height,
        texture,
    })
}

/// Encodes a [`Cmesh`] back to `.caramelcos` bytes (used by `cos-pack` and the round-trip test).
pub fn encode(mesh: &Cmesh) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend_from_slice(&MAGIC);
    out.extend_from_slice(&mesh.version.to_le_bytes());
    out.push(mesh.slot as u8);
    out.push(mesh.flags);
    out.extend_from_slice(&(mesh.bones.len() as u16).to_le_bytes());
    out.extend_from_slice(&(mesh.materials.len() as u16).to_le_bytes());
    out.extend_from_slice(&(mesh.clips.len() as u16).to_le_bytes());
    out.push(mesh.texture_format);
    out.push(0);
    out.extend_from_slice(&(mesh.vertices.len() as u32).to_le_bytes());
    out.extend_from_slice(&(mesh.indices.len() as u32).to_le_bytes());
    out.extend_from_slice(&mesh.texture_width.to_le_bytes());
    out.extend_from_slice(&mesh.texture_height.to_le_bytes());
    out.extend_from_slice(&(mesh.texture.len() as u32).to_le_bytes());

    for b in &mesh.bones {
        out.extend_from_slice(&b.name_hash.to_le_bytes());
        out.extend_from_slice(&(b.parent as u16).to_le_bytes());
        push_vec3(&mut out, b.pivot);
        push_vec3(&mut out, b.rest_rotation);
    }
    for v in &mesh.vertices {
        push_vec3(&mut out, v.position);
        push_vec3(&mut out, v.normal);
        out.extend_from_slice(&v.uv[0].to_le_bytes());
        out.extend_from_slice(&v.uv[1].to_le_bytes());
        out.extend_from_slice(&v.bone.to_le_bytes());
        out.extend_from_slice(&v.material.to_le_bytes());
    }
    for i in &mesh.indices {
        out.extend_from_slice(&i.to_le_bytes());
    }
    for m in &mesh.materials {
        out.extend_from_slice(&m.base_color);
        out.push(m.flags);
        out.extend_from_slice(&[0, 0, 0]);
    }
    for c in &mesh.clips {
        out.extend_from_slice(&c.name_hash.to_le_bytes());
        out.extend_from_slice(&(c.keys.len() as u16).to_le_bytes());
        for k in &c.keys {
            out.extend_from_slice(&k.time_ms.to_le_bytes());
            out.extend_from_slice(&k.bone.to_le_bytes());
            out.push(k.kind);
            out.push(0);
            push_vec3(&mut out, k.value);
        }
    }
    out.extend_from_slice(&mesh.texture);
    out
}

fn push_vec3(out: &mut Vec<u8>, v: [f32; 3]) {
    for c in v {
        out.extend_from_slice(&c.to_le_bytes());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_mesh() -> Cmesh {
        Cmesh {
            version: VERSION,
            slot: Slot::Wings,
            flags: 0b011,
            bones: vec![
                Bone { name_hash: name_hash("root"), parent: -1, pivot: [0.0, 0.0, 0.0], rest_rotation: [0.0; 3] },
                Bone { name_hash: name_hash("wing_left"), parent: 0, pivot: [2.0, 20.0, -3.0], rest_rotation: [0.0, 0.0, 15.0] },
            ],
            vertices: vec![
                Vertex { position: [0.0, 0.0, 0.0], normal: [0.0, 0.0, 1.0], uv: [0.0, 0.0], bone: 1, material: 0 },
                Vertex { position: [1.0, 0.0, 0.0], normal: [0.0, 0.0, 1.0], uv: [1.0, 0.0], bone: 1, material: 0 },
                Vertex { position: [0.0, 1.0, 0.0], normal: [0.0, 0.0, 1.0], uv: [0.0, 1.0], bone: 1, material: 0 },
            ],
            indices: vec![0, 1, 2],
            materials: vec![Material { base_color: [255, 200, 40, 255], flags: 0b101 }],
            clips: vec![Clip {
                name_hash: name_hash("flap"),
                keys: vec![
                    Keyframe { time_ms: 0, bone: 1, kind: 0, value: [0.0, 0.0, 0.0] },
                    Keyframe { time_ms: 1000, bone: 1, kind: 0, value: [0.0, 0.0, 60.0] },
                ],
            }],
            texture_format: 1,
            texture_width: 2,
            texture_height: 1,
            texture: vec![1, 2, 3, 4, 5, 6, 7, 8],
        }
    }

    #[test]
    fn a_mesh_round_trips_through_the_binary() {
        let mesh = sample_mesh();
        let bytes = encode(&mesh);
        assert_eq!(&bytes[0..4], &MAGIC);
        let back = decode(&bytes).expect("round-trip decode");
        assert_eq!(back, mesh);
        assert!(back.has_emissive() && back.is_double_sided());
        assert_eq!(back.bone_by_name("wing_left"), Some(1));
    }

    #[test]
    fn a_bad_magic_is_rejected() {
        let mut bytes = encode(&sample_mesh());
        bytes[0] = b'X';
        assert_eq!(decode(&bytes), Err(CmeshError::BadMagic));
    }

    #[test]
    fn an_unknown_version_is_rejected() {
        let mut bytes = encode(&sample_mesh());
        bytes[4] = 9;
        bytes[5] = 0;
        assert_eq!(decode(&bytes), Err(CmeshError::UnsupportedVersion(9)));
    }

    #[test]
    fn a_truncated_blob_is_rejected_not_panicked() {
        let bytes = encode(&sample_mesh());
        for cut in [0usize, 3, 8, 30, bytes.len() - 1] {
            let r = decode(&bytes[..cut]);
            assert!(r.is_err(), "a cut at {cut} must be an error, got {r:?}");
        }
    }

    #[test]
    fn trailing_bytes_are_rejected() {
        let mut bytes = encode(&sample_mesh());
        bytes.push(0);
        assert_eq!(decode(&bytes), Err(CmeshError::Trailing));
    }

    #[test]
    fn a_wild_count_is_rejected() {
        let mut bytes = encode(&sample_mesh());
        // vertex_count sits at offset 16 (4 magic + 2 ver + 1 slot + 1 flags + 2+2+2+1+1).
        bytes[16..20].copy_from_slice(&u32::MAX.to_le_bytes());
        assert_eq!(decode(&bytes), Err(CmeshError::TooManyCounts));
    }
}
