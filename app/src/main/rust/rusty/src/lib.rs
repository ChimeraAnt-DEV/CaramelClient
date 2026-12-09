//! `libcaramel_rusty.so` — the Rust planner behind the Rusty mode module.
//!
//! The planner is deliberately pure: it takes the device facts the launcher can read (memory,
//! cores, thermal state, battery saver, the user's aggressiveness) and returns a small profile the
//! launcher applies to the instance's own `options.txt` and to its own host work. It does not touch
//! the game process, and it cannot: a Bedrock client's renderer is a prebuilt binary the launcher
//! does not control. The honest claim is "this tunes the instance's settings and the launcher's
//! work", which is exactly what the Java side does with the result.
//!
//! The same rules are mirrored in `RustyModePlan.java` so the module still produces a plan when
//! this library is absent (a 32-bit build, a failed load). The Rust implementation is the source
//! of truth; the Java mirror is pinned against it by `RustyModePlanTest`.

pub mod governor;

use std::collections::BTreeMap;

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;

/// The device facts the planner reads. Defaults are the "unknown device" profile.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Input {
    pub ram_mb: i32,
    pub cores: i32,
    pub sdk: i32,
    pub thermal: i32,
    pub battery_saver: bool,
    pub low_memory: bool,
    pub aggression: i32,
    pub target_fps: i32,
}

impl Default for Input {
    fn default() -> Self {
        Self {
            ram_mb: 4096,
            cores: 8,
            sdk: 28,
            thermal: 0,
            battery_saver: false,
            low_memory: false,
            aggression: 70,
            target_fps: 60,
        }
    }
}

/// The profile the launcher applies. Every field maps to a real `options.txt` key or a launcher
/// knob; there is no field here that claims to change a running frame.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Plan {
    pub render_distance: i32,
    pub particle_distance: i32,
    pub max_framerate: i32,
    pub clouds: bool,
    pub fancy_skies: bool,
    pub smooth_lighting: bool,
    pub view_bobbing: bool,
    pub overlay_ms: i64,
    pub background_ms: i64,
    pub preset: &'static str,
    pub reason: &'static str,
}

fn clamp(value: i32, low: i32, high: i32) -> i32 {
    value.max(low).min(high)
}

/// The one rule. Kept free of I/O and Android types so `cargo test` exercises it on the host.
pub fn plan(input: &Input) -> Plan {
    let aggression = clamp(input.aggression, 0, 100);
    let thermal = clamp(input.thermal, 0, 3);
    let target_fps = clamp(input.target_fps, 30, 240);

    // Start from what the device's memory can hold, then step down for the user's aggressiveness
    // and for a device that is already hot or saving power.
    let mut render = if input.ram_mb < 3072 {
        6
    } else if input.ram_mb < 4096 {
        8
    } else if input.ram_mb < 6144 {
        10
    } else {
        12
    };
    render -= (aggression * 4 + 50) / 100;
    if thermal >= 2 {
        render -= 2;
    }
    if thermal >= 3 {
        render -= 2;
    }
    if input.battery_saver || input.low_memory {
        render -= 2;
    }
    let render = clamp(render, 4, 16);

    let mut particle = render - 2;
    if aggression >= 70 {
        particle -= 1;
    }
    if thermal >= 2 {
        particle -= 1;
    }
    let particle = clamp(particle, 2, 10);

    let max_framerate = if thermal >= 3 || input.battery_saver || input.low_memory {
        target_fps.min(30)
    } else if thermal >= 2 {
        target_fps.min(60)
    } else {
        target_fps
    };

    let overlay_ms = if aggression >= 80 {
        48
    } else if aggression >= 50 {
        32
    } else if aggression >= 25 {
        16
    } else {
        0
    };
    let background_ms = if aggression >= 80 {
        300_000
    } else if aggression >= 50 {
        120_000
    } else if aggression >= 25 {
        60_000
    } else {
        0
    };

    let preset = if thermal >= 2 || input.battery_saver || input.low_memory {
        "BATTERY"
    } else {
        "PERFORMANCE"
    };
    let reason = if input.low_memory {
        "low_memory"
    } else if input.battery_saver {
        "battery_saver"
    } else if thermal >= 3 {
        "thermal_throttled"
    } else if thermal >= 2 {
        "thermal_warm"
    } else if aggression >= 80 {
        "aggressive"
    } else if aggression <= 20 {
        "gentle"
    } else {
        "device_profile"
    };

    Plan {
        render_distance: render,
        particle_distance: particle,
        max_framerate,
        clouds: aggression < 50,
        fancy_skies: aggression < 70,
        smooth_lighting: true,
        view_bobbing: aggression < 60,
        overlay_ms,
        background_ms,
        preset,
        reason,
    }
}

impl Plan {
    /// `k=v;k=v` — the same wire shape the Java mirror decodes.
    pub fn encode(&self) -> String {
        format!(
            "render_distance={};particle_distance={};max_framerate={};clouds={};fancy_skies={};\
             smooth_lighting={};view_bobbing={};overlay_ms={};background_ms={};preset={};reason={}",
            self.render_distance,
            self.particle_distance,
            self.max_framerate,
            if self.clouds { 1 } else { 0 },
            if self.fancy_skies { 1 } else { 0 },
            if self.smooth_lighting { 1 } else { 0 },
            if self.view_bobbing { 1 } else { 0 },
            self.overlay_ms,
            self.background_ms,
            self.preset,
            self.reason,
        )
    }
}

fn bool_of(value: &str) -> bool {
    matches!(value, "1" | "true" | "TRUE" | "True")
}

/// Parses the launcher's compact input. Unknown keys are ignored, so the wire can grow.
pub fn parse(input: &str) -> Input {
    let mut map = BTreeMap::new();
    for part in input.split(';') {
        if let Some((key, value)) = part.split_once('=') {
            map.insert(key.trim().to_string(), value.trim().to_string());
        }
    }
    let mut out = Input::default();
    if let Some(value) = map.get("ram_mb").and_then(|v| v.parse().ok()) {
        out.ram_mb = value;
    }
    if let Some(value) = map.get("cores").and_then(|v| v.parse().ok()) {
        out.cores = value;
    }
    if let Some(value) = map.get("sdk").and_then(|v| v.parse().ok()) {
        out.sdk = value;
    }
    if let Some(value) = map.get("thermal").and_then(|v| v.parse().ok()) {
        out.thermal = value;
    }
    if let Some(value) = map.get("battery_saver") {
        out.battery_saver = bool_of(value);
    }
    if let Some(value) = map.get("low_memory") {
        out.low_memory = bool_of(value);
    }
    if let Some(value) = map.get("aggression").and_then(|v| v.parse().ok()) {
        out.aggression = value;
    }
    if let Some(value) = map.get("target_fps").and_then(|v| v.parse().ok()) {
        out.target_fps = value;
    }
    out
}

/// The complete string-to-string entry point the JNI shell calls.
pub fn plan_string(input: &str) -> String {
    plan(&parse(input)).encode()
}

fn to_jstring(env: &mut JNIEnv, text: &str) -> jstring {
    match env.new_string(text) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_org_chimeramc_client_core_minecraft_RustyModeNative_nativePlan<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    input: JString<'local>,
) -> jstring {
    let text: String = match env.get_string(&input) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let plan = plan_string(&text);
    to_jstring(&mut env, &plan)
}

/// One step of the live governor (see `governor.rs`). Input and output are the wire form.
#[no_mangle]
pub extern "system" fn Java_org_chimeramc_client_core_minecraft_RustyModeNative_nativeGovern<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    input: JString<'local>,
) -> jstring {
    let text: String = match env.get_string(&input) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let answer = governor::govern_string(&text);
    to_jstring(&mut env, &answer)
}

#[no_mangle]
pub extern "system" fn Java_org_chimeramc_client_core_minecraft_RustyModeNative_nativeVersion<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    to_jstring(&mut env, env!("CARGO_PKG_VERSION"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_throttled_device_is_capped_and_kept_cool() {
        let plan = plan(&Input {
            thermal: 3,
            target_fps: 120,
            ..Input::default()
        });
        assert_eq!(plan.max_framerate, 30);
        assert_eq!(plan.preset, "BATTERY");
        assert_eq!(plan.reason, "thermal_throttled");
        assert!(plan.render_distance <= 8);
    }

    #[test]
    fn battery_saver_is_treated_as_a_throttle() {
        let plan = plan(&Input {
            battery_saver: true,
            ..Input::default()
        });
        assert_eq!(plan.max_framerate, 30);
        assert_eq!(plan.reason, "battery_saver");
    }

    #[test]
    fn an_aggressive_profile_drops_clouds_and_pacing() {
        let plan = plan(&Input {
            aggression: 90,
            ram_mb: 8192,
            ..Input::default()
        });
        assert!(!plan.clouds);
        assert!(!plan.fancy_skies);
        assert!(!plan.view_bobbing);
        assert_eq!(plan.overlay_ms, 48);
        assert_eq!(plan.background_ms, 300_000);
        assert_eq!(plan.reason, "aggressive");
    }

    #[test]
    fn a_gentle_profile_leaves_the_game_alone() {
        let plan = plan(&Input {
            aggression: 0,
            ram_mb: 8192,
            ..Input::default()
        });
        assert!(plan.clouds);
        assert!(plan.fancy_skies);
        assert!(plan.view_bobbing);
        assert_eq!(plan.overlay_ms, 0);
        assert_eq!(plan.background_ms, 0);
        assert_eq!(plan.reason, "gentle");
    }

    #[test]
    fn low_memory_outranks_the_other_reasons() {
        let plan = plan(&Input {
            low_memory: true,
            battery_saver: true,
            thermal: 3,
            ..Input::default()
        });
        assert_eq!(plan.reason, "low_memory");
    }

    #[test]
    fn the_wire_round_trips() {
        let input = "ram_mb=8192;cores=8;sdk=34;thermal=1;battery_saver=0;low_memory=0;\
                     aggression=65;target_fps=90";
        let parsed = parse(input);
        assert_eq!(parsed.ram_mb, 8192);
        assert_eq!(parsed.target_fps, 90);
        let encoded = plan_string(input);
        assert!(encoded.contains("reason=device_profile"));
        assert!(encoded.contains("preset=PERFORMANCE"));
    }

    #[test]
    fn distances_stay_inside_the_safe_range() {
        for aggression in [0, 25, 50, 75, 100] {
            for thermal in 0..=3 {
                let plan = plan(&Input {
                    aggression,
                    thermal,
                    ram_mb: 2048,
                    ..Input::default()
                });
                assert!((4..=16).contains(&plan.render_distance));
                assert!((2..=10).contains(&plan.particle_distance));
            }
        }
    }
}
