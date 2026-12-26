import { useEffect, useState } from 'react';
import { HudOverlays } from './HudOverlays';
import { JsStage, loadStageCore } from './rustBridge';
import { StageCanvas, type CameraPreset } from './StageCanvas';
import type { StageCore, StageFrame, StagePayload } from './types';

const INITIAL_FRAME: StageFrame = {
  headYaw: 0,
  headPitch: 0,
  bodyBob: 0,
  weightShift: 0,
  armSway: 0,
  eye: 0,
  shake: 0,
  debrisAlive: 0,
  capeZ: 0,
};

export function App() {
  const [payload, setPayload] = useState<StagePayload>({});
  const [core, setCore] = useState<StageCore>(() => new JsStage());
  const [frame, setFrame] = useState<StageFrame>(INITIAL_FRAME);
  const [preset, setPreset] = useState<CameraPreset>('front');

  // Prefer the Rust core (wasm) when the build shipped it; fall back to the JS mirror otherwise.
  useEffect(() => {
    let alive = true;
    loadStageCore().then((c) => {
      if (alive) setCore(c);
    });
    return () => {
      alive = false;
    };
  }, []);

  // The Android host calls `window.caramelStage.configure(payload)` after the page loads.
  useEffect(() => {
    window.caramelStage = { configure: (p: StagePayload) => setPayload(p) };
    const pre = (window as unknown as { __CARAMEL_PAYLOAD__?: StagePayload }).__CARAMEL_PAYLOAD__;
    if (pre) setPayload(pre);
  }, []);

  return (
    <div style={{ position: 'absolute', inset: 0 }}>
      <StageCanvas payload={payload} core={core} preset={preset} onFrame={setFrame} />
      <HudOverlays payload={payload} frame={frame} preset={preset} onPreset={setPreset} />
    </div>
  );
}
