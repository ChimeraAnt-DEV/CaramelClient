import { useEffect, useRef } from 'react';
import * as THREE from 'three';
import { skinBox } from './skinBox';
import type { StageCore, StageFrame, StagePayload } from './types';

export type CameraPreset = 'front' | 'side' | 'back';

interface Props {
  payload: StagePayload;
  core: StageCore;
  preset: CameraPreset;
  onFrame: (frame: StageFrame) => void;
}

const PX = 1 / 16;
const PRESETS: Record<CameraPreset, [number, number, number]> = {
  front: [0, 1.15, 3.4],
  side: [3.3, 1.15, 0.6],
  back: [0, 1.15, -3.4],
};

function canvasTexture(canvas: HTMLCanvasElement): THREE.CanvasTexture {
  const tex = new THREE.CanvasTexture(canvas);
  tex.magFilter = THREE.NearestFilter;
  tex.minFilter = THREE.NearestFilter;
  tex.generateMipmaps = false;
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function loadTexture(dataUrl: string): Promise<THREE.Texture> {
  return new Promise((resolve, reject) => {
    new THREE.TextureLoader().load(
      dataUrl,
      (tex) => {
        tex.magFilter = THREE.NearestFilter;
        tex.minFilter = THREE.NearestFilter;
        tex.generateMipmaps = false;
        tex.colorSpace = THREE.SRGBColorSpace;
        resolve(tex);
      },
      undefined,
      reject,
    );
  });
}

/** A plain skin-tone skin, shown until the player's real skin loads (or when there is none). */
function solidSkin(): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 64;
  c.height = 64;
  const g = c.getContext('2d')!;
  g.fillStyle = '#b07a5a';
  g.fillRect(0, 0, 64, 64);
  g.fillStyle = '#3a2a1a';
  g.fillRect(8, 8, 8, 8); // head front backdrop
  g.fillStyle = '#b07a5a';
  g.fillRect(9, 10, 6, 6);
  g.fillStyle = '#ffffff';
  g.fillRect(10, 12, 1, 1);
  g.fillRect(13, 12, 1, 1);
  g.fillStyle = '#2a3b8f';
  g.fillRect(16, 20, 8, 12); // torso front
  g.fillStyle = '#2a3b8f';
  g.fillRect(40, 20, 4, 12);
  g.fillRect(32, 52, 4, 12);
  g.fillStyle = '#333333';
  g.fillRect(0, 20, 4, 12);
  g.fillRect(16, 52, 4, 12);
  return canvasTexture(c);
}

/** A cape sheet with the official 64x32 layout from the equipped cape's colours. */
function capeTexture(cape: NonNullable<StagePayload['cape']>): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 64;
  c.height = 32;
  const g = c.getContext('2d')!;
  g.fillStyle = cape.base;
  g.fillRect(0, 0, 64, 32);
  // Visible back panel at x=12..21, y=1..16, with an accent trim just inside it.
  g.fillStyle = cape.accent;
  g.fillRect(12, 1, 10, 1);
  g.fillRect(12, 16, 10, 1);
  g.fillRect(12, 1, 1, 16);
  g.fillRect(21, 1, 1, 16);
  if (cape.pattern && cape.pattern !== 'SOLID') {
    g.fillStyle = cape.accent;
    for (let y = 3; y < 16; y += 3) g.fillRect(13, y, 8, 1);
  }
  if (cape.animated) {
    const grad = g.createLinearGradient(12, 1, 12, 17);
    grad.addColorStop(0, 'rgba(255,255,255,0)');
    grad.addColorStop(0.5, 'rgba(255,255,255,0.45)');
    grad.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = grad;
    g.fillRect(12, 1, 10, 16);
  }
  return canvasTexture(c);
}

interface StageColors {
  horizon: string;
  ground: string;
  podium: string;
}

const DEFAULT_COLORS: StageColors = { horizon: '#78aadc', ground: '#506e46', podium: '#82644a' };

function rgb(hex: string): [number, number, number] {
  const m = /^#?([0-9a-f]{6})$/i.exec(hex.trim());
  if (!m) return [128, 128, 128];
  const n = parseInt(m[1], 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

async function sampleWorld(icon: string | null | undefined): Promise<StageColors> {
  if (!icon) return DEFAULT_COLORS;
  try {
    const img = new Image();
    img.src = icon;
    await img.decode();
    const c = document.createElement('canvas');
    c.width = Math.max(1, Math.min(img.width, 64));
    c.height = Math.max(1, Math.min(img.height, 36));
    const g = c.getContext('2d')!;
    g.drawImage(img, 0, 0, c.width, c.height);
    const data = g.getImageData(0, 0, c.width, c.height).data;
    const band = (x0: number, y0: number, y1: number) => {
      let r = 0;
      let gr = 0;
      let b = 0;
      let n = 0;
      for (let y = y0; y < y1; y++) {
        for (let x = 0; x < c.width; x++) {
          const i = (y * c.width + x) * 4;
          r += data[i];
          gr += data[i + 1];
          b += data[i + 2];
          n++;
        }
      }
      return `rgb(${Math.round(r / n)}, ${Math.round(gr / n)}, ${Math.round(b / n)})`;
    };
    return {
      horizon: band(0, 0, Math.max(1, Math.floor(c.height / 5))),
      ground: band(0, c.height - Math.max(1, Math.floor(c.height / 5)), c.height),
      podium: band(0, 0, c.height),
    };
  } catch {
    return DEFAULT_COLORS;
  }
}

function gradientTexture(colors: StageColors): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 4;
  c.height = 256;
  const g = c.getContext('2d')!;
  const grad = g.createLinearGradient(0, 0, 0, 256);
  grad.addColorStop(0, colors.horizon);
  grad.addColorStop(0.55, colors.horizon);
  grad.addColorStop(1, colors.ground);
  g.fillStyle = grad;
  g.fillRect(0, 0, 4, 256);
  return canvasTexture(c);
}

/** The WebGL2 stage. Built once per payload/core, driven each frame by the Rust core. */
export function StageCanvas({ payload, core, preset, onFrame }: Props) {
  const mountRef = useRef<HTMLDivElement>(null);
  const presetRef = useRef(preset);
  const onFrameRef = useRef(onFrame);
  presetRef.current = preset;
  onFrameRef.current = onFrame;

  useEffect(() => {
    const container = mountRef.current;
    if (!container) return;

    const renderer = new THREE.WebGLRenderer({ alpha: true, antialias: true });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.setSize(container.clientWidth || 1, container.clientHeight || 1, false);
    renderer.setClearColor(0x000000, 0);
    renderer.domElement.style.width = '100%';
    renderer.domElement.style.height = '100%';
    container.appendChild(renderer.domElement);

    const scene = new THREE.Scene();
    const camera = new THREE.PerspectiveCamera(
      35,
      (container.clientWidth || 1) / (container.clientHeight || 1),
      0.1,
      100,
    );
    camera.position.set(...PRESETS.front);
    camera.lookAt(0, 1.0, 0);

    scene.add(new THREE.HemisphereLight(0xdfefff, 0x304050, 0.9));
    const key = new THREE.DirectionalLight(0xffffff, 1.25);
    key.position.set(2, 4, 3);
    scene.add(key);
    const fill = new THREE.DirectionalLight(0x9fb8ff, 0.45);
    fill.position.set(-3, 1.5, 1.5);
    scene.add(fill);
    const rim = new THREE.DirectionalLight(0xffe0b0, 0.6);
    rim.position.set(0, 2.5, -3);
    scene.add(rim);

    const root = new THREE.Group();
    root.scale.setScalar(PX);
    scene.add(root);

    const skinMaterial = new THREE.MeshLambertMaterial({ map: solidSkin(), side: THREE.DoubleSide });
    const part = (w: number, h: number, d: number, u: number, v: number, texH: number) =>
      new THREE.Mesh(skinBox(w, h, d, u, v, 64, texH), skinMaterial);

    // Body y 12..24.
    const body = part(8, 12, 4, 16, 16, 64);
    body.position.y = 12;
    root.add(body);

    const headGroup = new THREE.Group();
    headGroup.position.set(0, 24, 0);
    root.add(headGroup);
    const head = part(8, 8, 8, 0, 0, 64);
    headGroup.add(head);

    // Eyelid: a thin quad on the head front, shown when the core says Closed.
    const lidMat = new THREE.MeshBasicMaterial({ color: 0xb07a5a, transparent: true, opacity: 0.95 });
    const lid = new THREE.Mesh(new THREE.PlaneGeometry(8, 1.6), lidMat);
    lid.position.set(0, 3.5, 4.06);
    lid.visible = false;
    headGroup.add(lid);

    const makeArm = (x: number, u: number, v: number) => {
      const g = new THREE.Group();
      g.position.set(x, 24, 0);
      const m = part(4, 12, 4, u, v, 64);
      m.position.y = -12;
      g.add(m);
      root.add(g);
      return g;
    };
    const armL = makeArm(-6, 40, 16);
    const armR = makeArm(6, 32, 48);

    const makeLeg = (x: number, u: number, v: number) => {
      const g = new THREE.Group();
      g.position.set(x, 12, 0);
      const m = part(4, 12, 4, u, v, 64);
      m.position.y = -12;
      g.add(m);
      root.add(g);
      return g;
    };
    makeLeg(-2, 0, 16);
    makeLeg(2, 16, 48);

    // Cape: a real 10x16x1 slab with the official 64x32 box UVs.
    const capeMat = new THREE.MeshLambertMaterial({ side: THREE.DoubleSide });
    const capeMesh = new THREE.Mesh(skinBox(10, 16, 1, 0, 0, 64, 32), capeMat);
    capeMesh.position.set(0, 8, -2.5);
    capeMesh.visible = false;
    root.add(capeMesh);
    if (payload.cape) {
      capeMat.map = capeTexture(payload.cape);
      capeMat.needsUpdate = true;
      capeMesh.visible = true;
    }

    // Podium under the feet, in world blocks.
    const podium = new THREE.Mesh(
      new THREE.BoxGeometry(2.2, 0.3, 2.2),
      new THREE.MeshLambertMaterial({ color: 0x82644a }),
    );
    podium.position.y = -0.15;
    scene.add(podium);

    // Debris for the TNT reaction (visual only; the core owns the count and timing).
    const debrisGroup = new THREE.Group();
    scene.add(debrisGroup);
    const debris: { mesh: THREE.Mesh; vel: THREE.Vector3; life: number }[] = [];
    const debrisMat = new THREE.MeshLambertMaterial({ color: 0x8a8a8a });
    let prevDebris = 0;

    const spawnDebris = (count: number) => {
      const geom = new THREE.BoxGeometry(0.09, 0.09, 0.09);
      for (let i = 0; i < count; i++) {
        const m = new THREE.Mesh(geom, debrisMat);
        m.position.set(0, 1.9, 0);
        debrisGroup.add(m);
        debris.push({
          mesh: m,
          vel: new THREE.Vector3((Math.random() - 0.5) * 4, Math.random() * 3 + 1.5, (Math.random() - 0.5) * 4),
          life: 1.6 + Math.random(),
        });
      }
    };

    const raycaster = new THREE.Raycaster();
    const pointer = new THREE.Vector2();
    const onPointerDown = (ev: PointerEvent) => {
      const rect = renderer.domElement.getBoundingClientRect();
      pointer.x = ((ev.clientX - rect.left) / rect.width) * 2 - 1;
      pointer.y = -((ev.clientY - rect.top) / rect.height) * 2 + 1;
      raycaster.setFromCamera(pointer, camera);
      const hit = raycaster.intersectObject(head, true).length > 0;
      if (hit) {
        core.tapHead();
        window.CaramelNative?.haptic?.('tnt');
      }
    };
    const onPointerMove = (ev: PointerEvent) => {
      const rect = renderer.domElement.getBoundingClientRect();
      const nx = ((ev.clientX - rect.left) / rect.width) * 2 - 1;
      const ny = ((ev.clientY - rect.top) / rect.height) * 2 - 1;
      core.look(nx * 0.6, -ny * 0.4);
    };
    renderer.domElement.addEventListener('pointerdown', onPointerDown);
    renderer.domElement.addEventListener('pointermove', onPointerMove);

    let frameAccum = 0;
    const clock = new THREE.Clock();
    let raf = 0;
    const targetCam = new THREE.Vector3(...PRESETS.front);

    const animate = () => {
      raf = requestAnimationFrame(animate);
      const dt = Math.min(clock.getDelta(), 0.05);
      const frame = core.tick(dt);

      // Camera preset easing.
      targetCam.set(...PRESETS[presetRef.current]);
      camera.position.lerp(targetCam, 0.08);
      camera.lookAt(0, 1.0, 0);
      if (frame.shake > 0.02) {
        const s = frame.shake * 0.05;
        camera.position.x += (Math.random() - 0.5) * s;
        camera.position.y += (Math.random() - 0.5) * s;
      }

      // Pose.
      root.position.y = (frame.bodyBob / 16) * 0.15;
      root.rotation.z = frame.weightShift;
      headGroup.rotation.y = frame.headYaw;
      headGroup.rotation.x = frame.headPitch;
      armL.rotation.x = 0.05 + frame.armSway;
      armR.rotation.x = 0.05 - frame.armSway;
      lid.visible = frame.eye === 3;
      capeMesh.position.z = -2.5 + (frame.capeZ / 16) * 0.2;
      capeMesh.rotation.x = 0.06 + Math.abs(frame.capeZ) * 0.01;

      if (frame.debrisAlive > 0 && prevDebris === 0) spawnDebris(frame.debrisAlive);
      prevDebris = frame.debrisAlive;

      for (let i = debris.length - 1; i >= 0; i--) {
        const d = debris[i];
        d.vel.y -= 9.8 * dt;
        d.mesh.position.addScaledVector(d.vel, dt);
        if (d.mesh.position.y < 0.02) {
          d.mesh.position.y = 0.02;
          d.vel.y = Math.abs(d.vel.y) * 0.45;
          d.vel.x *= 0.7;
          d.vel.z *= 0.7;
        }
        d.life -= dt;
        if (d.life <= 0) {
          debrisGroup.remove(d.mesh);
          debris.splice(i, 1);
        }
      }

      frameAccum += dt;
      if (frameAccum >= 0.1) {
        frameAccum = 0;
        onFrameRef.current(frame);
      }
      renderer.render(scene, camera);
    };
    animate();

    const resize = () => {
      const w = container.clientWidth || 1;
      const h = container.clientHeight || 1;
      renderer.setSize(w, h, false);
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
    };
    const observer = new ResizeObserver(resize);
    observer.observe(container);

    let disposed = false;
    (async () => {
      const colors = await sampleWorld(payload.world?.icon);
      if (disposed) return;
      scene.background = gradientTexture(colors);
      podium.material = new THREE.MeshLambertMaterial({ color: new THREE.Color(colors.podium) });
      if (payload.skin) {
        try {
          const tex = await loadTexture(payload.skin);
          if (!disposed) {
            skinMaterial.map = tex;
            skinMaterial.needsUpdate = true;
          }
        } catch {
          /* keep the solid fallback */
        }
      }
    })();

    return () => {
      disposed = true;
      cancelAnimationFrame(raf);
      observer.disconnect();
      renderer.domElement.removeEventListener('pointerdown', onPointerDown);
      renderer.domElement.removeEventListener('pointermove', onPointerMove);
      scene.traverse((obj) => {
        const mesh = obj as THREE.Mesh;
        if (mesh.geometry) mesh.geometry.dispose();
        const mat = mesh.material as THREE.Material | THREE.Material[] | undefined;
        if (Array.isArray(mat)) mat.forEach((m) => m.dispose());
        else mat?.dispose();
      });
      renderer.dispose();
      if (renderer.domElement.parentElement === container) {
        container.removeChild(renderer.domElement);
      }
    };
  }, [payload, core]);

  return <div ref={mountRef} style={{ position: 'absolute', inset: 0 }} />;
}
