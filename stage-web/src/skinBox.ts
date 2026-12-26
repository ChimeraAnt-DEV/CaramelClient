import * as THREE from 'three';

/**
 * A Minecraft-textured box: the six faces of a player part (or the cape slab) UV-mapped from the
 * standard box unwrap of a 64x64 skin or 64x32 cape sheet.
 *
 * Positions are in model pixels; the caller scales the root by 1/16 to reach blocks. UVs are the
 * nearest-neighbour texel rect for each face, so the stage shows crisp pixel art rather than a blur.
 */

type FaceName = 'up' | 'down' | 'east' | 'west' | 'south' | 'north';

interface FaceSpec {
  name: FaceName;
  normal: [number, number, number];
  corners: (x0: number, x1: number, y0: number, y1: number, z0: number, z1: number) => number[][];
  /** Normalised (s, t) within the face for a corner relative to the box min corner. */
  st: (cx: number, cy: number, cz: number, sx: number, sy: number, sz: number) => [number, number];
  /** The face's texel rect in the box unwrap. */
  rect: (u: number, v: number, sx: number, sy: number, sz: number) => [number, number, number, number];
}

const FACES: FaceSpec[] = [
  {
    name: 'up',
    normal: [0, 1, 0],
    corners: (x0, x1, _y0, y1, z0, z1) => [
      [x0, y1, z0],
      [x0, y1, z1],
      [x1, y1, z1],
      [x1, y1, z0],
    ],
    st: (cx, _cy, cz, sx, _sy, sz) => [cx / sx, 1 - cz / sz],
    rect: (u, v, sx, _sy, sz) => [u + sz, v, sx, sz],
  },
  {
    name: 'down',
    normal: [0, -1, 0],
    corners: (x0, x1, y0, _y1, z0, z1) => [
      [x0, y0, z1],
      [x1, y0, z1],
      [x1, y0, z0],
      [x0, y0, z0],
    ],
    st: (cx, _cy, cz, sx, _sy, sz) => [cx / sx, cz / sz],
    rect: (u, v, sx, _sy, sz) => [u + sz + sx, v, sx, sz],
  },
  {
    name: 'east',
    normal: [1, 0, 0],
    corners: (_x0, x1, y0, y1, z0, z1) => [
      [x1, y0, z1],
      [x1, y1, z1],
      [x1, y1, z0],
      [x1, y0, z0],
    ],
    st: (_cx, cy, cz, _sx, sy, sz) => [1 - cz / sz, 1 - cy / sy],
    rect: (u, v, sx, sy, sz) => [u + sz + sx, v + sz, sz, sy],
  },
  {
    name: 'west',
    normal: [-1, 0, 0],
    corners: (x0, _x1, y0, y1, z0, z1) => [
      [x0, y0, z0],
      [x0, y1, z0],
      [x0, y1, z1],
      [x0, y0, z1],
    ],
    st: (_cx, cy, cz, _sx, sy, sz) => [cz / sz, 1 - cy / sy],
    rect: (u, v, _sx, sy, sz) => [u, v + sz, sz, sy],
  },
  {
    name: 'south',
    normal: [0, 0, 1],
    corners: (x0, x1, y0, y1, _z0, z1) => [
      [x0, y0, z1],
      [x0, y1, z1],
      [x1, y1, z1],
      [x1, y0, z1],
    ],
    st: (cx, cy, _cz, sx, sy, _sz) => [cx / sx, 1 - cy / sy],
    rect: (u, v, sx, sy, sz) => [u + sz, v + sz, sx, sy],
  },
  {
    name: 'north',
    normal: [0, 0, -1],
    corners: (x0, x1, y0, y1, z0, _z1) => [
      [x1, y0, z0],
      [x1, y1, z0],
      [x0, y1, z0],
      [x0, y0, z0],
    ],
    st: (cx, cy, _cz, sx, sy, _sz) => [1 - cx / sx, 1 - cy / sy],
    rect: (u, v, sx, sy, sz) => [u + sz + sx + sz, v + sz, sx, sy],
  },
];

export function skinBox(
  width: number,
  height: number,
  depth: number,
  u: number,
  v: number,
  texW = 64,
  texH = 64,
): THREE.BufferGeometry {
  const sx = width;
  const sy = height;
  const sz = depth;
  const x0 = -sx / 2;
  const x1 = sx / 2;
  const y0 = 0;
  const y1 = sy;
  const z0 = -sz / 2;
  const z1 = sz / 2;

  const positions: number[] = [];
  const normals: number[] = [];
  const uvs: number[] = [];
  const indices: number[] = [];

  for (const face of FACES) {
    const corners = face.corners(x0, x1, y0, y1, z0, z1);
    const [ru, rv, rw, rh] = face.rect(u, v, sx, sy, sz);
    const base = positions.length / 3;
    for (const c of corners) {
      positions.push(c[0], c[1], c[2]);
      normals.push(face.normal[0], face.normal[1], face.normal[2]);
      const [s, t] = face.st(c[0] - x0, c[1] - y0, c[2] - z0, sx, sy, sz);
      const texelX = ru + s * rw;
      const texelY = rv + t * rh;
      uvs.push(texelX / texW, 1 - texelY / texH);
    }
    indices.push(base, base + 1, base + 2, base, base + 2, base + 3);
  }

  const geom = new THREE.BufferGeometry();
  geom.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geom.setAttribute('normal', new THREE.Float32BufferAttribute(normals, 3));
  geom.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geom.setIndex(indices);
  return geom;
}
