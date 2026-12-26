export interface CapeSpec {
  id: string;
  base: string;
  accent: string;
  pattern: string;
  animated: boolean;
}

export interface WorldSpec {
  name: string;
  line1: string;
  line2: string;
  /** A PNG data URL of the world's 256x144 icon, or null. */
  icon?: string | null;
}

export interface CosmeticSpec {
  id: string;
  slot: string;
  /** Base64 `.caramelcos` bytes, when the launcher exported them. */
  cmcs?: string | null;
}

export interface StagePayload {
  skin?: string | null;
  cape?: CapeSpec | null;
  world?: WorldSpec | null;
  cosmetics?: CosmeticSpec[];
}

/** One stage frame, the same fields stage-core publishes. */
export interface StageFrame {
  headYaw: number;
  headPitch: number;
  bodyBob: number;
  weightShift: number;
  armSway: number;
  /** 0 Open, 1 Wide, 2 Wince, 3 Closed. */
  eye: number;
  shake: number;
  debrisAlive: number;
  capeZ: number;
}

export interface StageCore {
  tick(dt: number): StageFrame;
  look(yaw: number, pitch: number): void;
  tapHead(): void;
}

declare global {
  interface Window {
    caramelStage?: { configure: (payload: StagePayload) => void };
    CaramelNative?: { haptic?: (kind: string) => void; sfx?: (name: string) => void };
  }
}
