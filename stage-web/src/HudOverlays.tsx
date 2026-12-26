import { AnimatePresence, motion } from 'framer-motion';
import type { CSSProperties } from 'react';
import type { CameraPreset } from './StageCanvas';
import type { StageFrame, StagePayload } from './types';

interface Props {
  payload: StagePayload;
  frame: StageFrame;
  preset: CameraPreset;
  onPreset: (preset: CameraPreset) => void;
}

const panel: CSSProperties = {
  display: 'flex',
  gap: 10,
  alignItems: 'center',
  background: 'rgba(12, 16, 28, 0.72)',
  border: '1px solid rgba(255,255,255,0.12)',
  borderRadius: 14,
  padding: '8px 12px',
  color: '#fff',
  backdropFilter: 'blur(8px)',
  WebkitBackdropFilter: 'blur(8px)',
};

const btn: CSSProperties = {
  pointerEvents: 'auto',
  minWidth: 64,
  padding: '6px 10px',
  borderRadius: 10,
  border: '1px solid rgba(255,255,255,0.16)',
  background: 'rgba(12,16,28,0.72)',
  color: '#fff',
  fontSize: 12,
  textTransform: 'capitalize',
  cursor: 'pointer',
};

function Chip({ label }: { label: string }) {
  return (
    <span
      style={{
        background: 'rgba(12,16,28,0.72)',
        border: '1px solid rgba(255,255,255,0.12)',
        borderRadius: 999,
        padding: '4px 10px',
        color: '#e8eefc',
        fontSize: 11,
      }}
    >
      {label}
    </span>
  );
}

/** React HUD over the WebGL stage: the world badge, the equipped cosmetic chips, and camera presets. */
export function HudOverlays({ payload, frame, preset, onPreset }: Props) {
  const world = payload.world;
  const cape = payload.cape;
  const boom = frame.shake > 0.25;
  return (
    <div style={{ position: 'absolute', inset: 0, pointerEvents: 'none' }}>
      {world && (
        <motion.div
          initial={{ opacity: 0, y: -10 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ type: 'spring', stiffness: 220, damping: 24 }}
          style={{ position: 'absolute', top: 12, left: 12 }}
        >
          <div style={panel}>
            {world.icon && (
              <img
                src={world.icon}
                alt=""
                style={{ width: 56, height: 32, objectFit: 'cover', borderRadius: 8 }}
              />
            )}
            <div>
              <div style={{ fontWeight: 600, fontSize: 13 }}>{world.name}</div>
              <div style={{ fontSize: 11, opacity: 0.7 }}>
                {world.line1}
                {world.line2 ? ` · ${world.line2}` : ''}
              </div>
            </div>
          </div>
        </motion.div>
      )}

      <div style={{ position: 'absolute', bottom: 12, left: 12, display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        {cape && <Chip label={`Cape: ${cape.id}`} />}
        {(payload.cosmetics ?? []).slice(0, 4).map((c) => (
          <Chip key={c.id} label={`${c.slot}: ${c.id}`} />
        ))}
      </div>

      <div style={{ position: 'absolute', top: 12, right: 12, display: 'flex', flexDirection: 'column', gap: 6 }}>
        {(['front', 'side', 'back'] as CameraPreset[]).map((p) => (
          <button key={p} onClick={() => onPreset(p)} style={{ ...btn, opacity: preset === p ? 1 : 0.55 }}>
            {p}
          </button>
        ))}
      </div>

      <AnimatePresence>
        {boom && (
          <motion.div
            key="boom"
            initial={{ opacity: 0, scale: 0.6 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 1.4 }}
            style={{
              position: 'absolute',
              top: '38%',
              left: 0,
              right: 0,
              textAlign: 'center',
              fontSize: 28,
              fontWeight: 800,
              color: '#ffcf4a',
              textShadow: '0 2px 12px rgba(0,0,0,0.9)',
            }}
          >
            BOOM!
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}
