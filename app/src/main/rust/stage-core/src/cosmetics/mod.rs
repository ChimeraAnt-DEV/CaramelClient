//! The `.caramelcos` decoder and keyframe evaluator shared with BerryAPI's runtime loader.

pub mod anim_eval;
pub mod cmesh_codec;

pub use anim_eval::{duration_ms, evaluate, ChannelValue};
pub use cmesh_codec::{
    decode, encode, name_hash, Cmesh, CmeshError, Clip, Keyframe, Material, Slot, Vertex, Bone,
    MAGIC, VERSION,
};
