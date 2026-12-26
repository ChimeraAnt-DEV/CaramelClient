import * as THREE from 'three';

/**
 * The pure fallback stage core, mirroring `stage-core` field for field.
 *
 * The Rust core is preferred (loaded from `stage_core.wasm` when the build stage ships it). This
 * TypeScript implementation keeps the stage alive when the wasm binary is absent, with the same
 * blink window, critically damped head look and 0.45s TNT fuse so behaviour does not visibly change
 * between the two backends.
 */

const BLINK_MIN = 2.8;
const BLINK_MAX = 6.2;
const CLOSED_SECONDS = 0.12;
const DOUBLE_SECONDS = 0.1;
const DOUBLE_CHANCE = 0.25;
const FUSE_SECONDS = 0.45;
const TRAUMA_DECAY = 1.8;

class Rng {
  private state: number;
  constructor(seed: number) {
    this.state = (seed >>> 0) || 0x9e3779b9;
  }
  nextU32(): number {
    let x = this.state;
    x ^= x << 13;
    x >>>= 0;
    x ^= x >>> 17;
    x ^= x << 5;
    x >>>= 0;
    this.state = x;
    return x;
  }
  nextF32(): number {
    return (this.nextU32() >>> 8) / (1 << 24);
  }
  range(lo: number, hi: number): number {
    return lo + (hi - lo) * this.nextF32();
  }
}

class Damped {
  value = 0;
  target = 0;
  velocity = 0;
  constructor(private omega: number) {}
  step(dt: number): void {
    if (!(dt > 0)) return;
    const d = Math.min(dt, 0.1);
    const x = this.value - this.target;
    const e = Math.exp(-this.omega * d);
    const temp = (this.velocity + this.omega * x) * d;
    this.value = this.target + (x + temp) * e;
    this.velocity = (this.velocity - this.omega * temp) * e;
    if (!Number.isFinite(this.value)) {
      this.value = this.target;
      this.velocity = 0;
    }
  }
}

const clamp = (v: number, lo: number, hi: number) => (v < lo ? lo : v > hi ? hi : v);

export class JsStage {
  private rng: Rng;
  private clock = 0;
  private nextIn: number;
  private closedFor = 0;
  private doublePending = false;
  private open = true;
  private override: number | null = null;
  private overrideRemaining = 0;
  private yaw = new Damped(9);
  private pitch = new Damped(9);
  private fusing = false;
  private fuse = 0;
  private trauma = 0;
  private capeZ = 0;
  private debris = 0;
  private debrisLife = 0;

  constructor(seed = 0xc0ffee) {
    this.rng = new Rng(seed ^ 0x2222);
    this.nextIn = this.rng.range(BLINK_MIN, BLINK_MAX);
  }

  look(yaw: number, pitch: number): void {
    this.yaw.target = clamp(yaw, -0.6, 0.6);
    this.pitch.target = clamp(pitch, -0.4, 0.4);
  }

  tapHead(): void {
    if (!this.fusing) {
      this.fusing = true;
      this.fuse = FUSE_SECONDS;
    }
  }

  tick(dt: number): import('./types').StageFrame {
    const step = dt > 0 && Number.isFinite(dt) ? Math.min(dt, 0.1) : 0;
    this.clock += step;
    this.trauma = Math.max(0, this.trauma - step * TRAUMA_DECAY);

    // Blink clock.
    if (this.override !== null) {
      this.overrideRemaining -= step;
      if (this.overrideRemaining <= 0) this.override = null;
    }
    if (this.closedFor > 0) {
      this.closedFor -= step;
      if (this.closedFor <= 0) {
        if (this.doublePending) {
          this.doublePending = false;
          this.closedFor = DOUBLE_SECONDS;
          this.open = false;
        } else {
          this.open = true;
        }
      } else {
        this.open = false;
      }
    } else {
      this.open = true;
      this.nextIn -= step;
      if (this.nextIn <= 0) {
        this.closedFor = CLOSED_SECONDS;
        this.open = false;
        this.doublePending = this.rng.nextF32() < DOUBLE_CHANCE;
        this.nextIn = this.rng.range(BLINK_MIN, BLINK_MAX);
      }
    }

    // Fuse.
    if (this.fusing) {
      this.fuse -= step;
      if (this.fuse <= 0) {
        this.fusing = false;
        this.fuse = 0;
        this.trauma = 1;
        this.debris = 24 + (this.rng.nextU32() % 13);
        this.debrisLife = 2.2;
        this.capeZ = -6;
        this.override = 2; // Wince
        this.overrideRemaining = 0.6;
      }
    }
    if (this.debrisLife > 0) {
      this.debrisLife -= step;
      if (this.debrisLife <= 0) this.debris = 0;
    }
    this.capeZ *= 1 - clamp(step * 3, 0, 1);

    this.yaw.step(step);
    this.pitch.step(step);
    const bob = Math.sin((Math.PI * 2 * this.clock) / 3.6) * 0.6;

    const eye = this.override ?? (this.open ? 0 : 3);
    return {
      headYaw: this.yaw.value,
      headPitch: this.pitch.value,
      bodyBob: bob,
      weightShift: 0,
      armSway: 0,
      eye,
      shake: this.trauma * this.trauma,
      debrisAlive: this.debris,
      capeZ: this.capeZ,
    };
  }
}

interface WasmExports {
  stage_init: (seed: number) => void;
  stage_tick: (dt: number) => void;
  stage_look: (yaw: number, pitch: number) => void;
  stage_tap_head: () => void;
  stage_head_yaw: () => number;
  stage_head_pitch: () => number;
  stage_body_bob: () => number;
  stage_weight_shift: () => number;
  stage_arm_sway: () => number;
  stage_eye_state: () => number;
  stage_shake: () => number;
  stage_debris: () => number;
  stage_cape_z: () => number;
}

/**
 * Reads the wasm bytes. `fetch` is blocked for `file://` URLs by Android WebView, so an XHR with an
 * arraybuffer response is used; the host enables `allowFileAccessFromFileURLs` for exactly this.
 */
function loadBytes(url: string): Promise<ArrayBuffer> {
  return new Promise((resolve, reject) => {
    try {
      const xhr = new XMLHttpRequest();
      xhr.open('GET', url, true);
      xhr.responseType = 'arraybuffer';
      xhr.onload = () => {
        if (xhr.status === 0 || xhr.status === 200) resolve(xhr.response as ArrayBuffer);
        else reject(new Error(`wasm status ${xhr.status}`));
      };
      xhr.onerror = () => reject(new Error('wasm request failed'));
      xhr.send();
    } catch (e) {
      reject(e);
    }
  });
}

/** Loads the Rust core's wasm, falling back to {@link JsStage} when it is not present. */
export async function loadStageCore(seed = 0xc0ffee): Promise<import('./types').StageCore> {
  try {
    const url = new URL('stage_core.wasm', window.location.href).toString();
    const bytes = await loadBytes(url);
    const { instance } = await WebAssembly.instantiate(bytes, {});
    const e = instance.exports as unknown as WasmExports;
    if (typeof e.stage_init !== 'function') throw new Error('unexpected exports');
    e.stage_init(seed >>> 0);
    return {
      look: (y, p) => e.stage_look(y, p),
      tapHead: () => e.stage_tap_head(),
      tick: (dt) => {
        e.stage_tick(dt);
        return {
          headYaw: e.stage_head_yaw(),
          headPitch: e.stage_head_pitch(),
          bodyBob: e.stage_body_bob(),
          weightShift: e.stage_weight_shift(),
          armSway: e.stage_arm_sway(),
          eye: e.stage_eye_state(),
          shake: e.stage_shake(),
          debrisAlive: e.stage_debris(),
          capeZ: e.stage_cape_z(),
        };
      },
    };
  } catch {
    return new JsStage(seed);
  }
}
