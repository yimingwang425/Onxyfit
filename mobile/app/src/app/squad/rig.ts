/**
 * The body of a squad character: a small 3D skeleton drawn as flat line art.
 *
 * Body space: a = the character's left, b = up, c = the way it faces. World: x right, y up, z towards the
 * viewer. Hands and feet are given as places to reach and the joints follow (two-bone IK), so a hand really
 * touches the mouth and feet stay on the floor however deep the squat.
 */
export type V3 = [number, number, number];
export type CharacterId = 'milo' | 'rhea' | 'juno' | 'kai' | 'noa' | 'coach';
export type Face = 'calm' | 'happy' | 'proud' | 'shock' | 'strain' | 'deadpan' | 'sleepy' | 'sad' | 'dizzy' | 'shut' | 'suspicious' | 'focus';

export const DEG = Math.PI / 180;
export const add = (p: V3, q: V3, k = 1): V3 => [p[0] + q[0] * k, p[1] + q[1] * k, p[2] + q[2] * k];
export const mix = (a: number, b: number, t: number) => a + (b - a) * t;
export const mix3 = (p: V3, q: V3, t: number): V3 => [mix(p[0], q[0], t), mix(p[1], q[1], t), mix(p[2], q[2], t)];
const sub = (p: V3, q: V3): V3 => add(p, q, -1);
const len = (p: V3) => Math.hypot(p[0], p[1], p[2]);
const unit = (p: V3): V3 => { const n = len(p) || 1; return [p[0] / n, p[1] / n, p[2] / n]; };
const dot = (p: V3, q: V3) => p[0] * q[0] + p[1] * q[1] + p[2] * q[2];

export interface Look {
  top: string; height: number; wide: number; shorts: boolean; shoe: string;
  /** How it moves. tempo: time taken; size: how far; slump: how the back hangs; snap: 0 floats, 1 snaps. */
  tempo: number; size: number; slump: number; snap: number;
  /** Two of them are known by how they carry themselves: 'drill' as if on parade, 'limp' as if at the end of a very long day. */
  manner?: 'drill' | 'limp';
}

export const LOOKS: Record<CharacterId, Look> = {
  milo: { top: '#F2B84B', height: .94, wide: .9, shorts: true, shoe: '#fff', tempo: .95, size: .85, slump: -4, snap: .6, manner: 'drill' },
  rhea: { top: '#D9563F', height: 1.03, wide: .94, shorts: false, shoe: '#fff', tempo: .72, size: .8, slump: -3, snap: 1 },
  juno: { top: '#3E7BFA', height: .98, wide: 1, shorts: false, shoe: '#F2B84B', tempo: .8, size: 1.25, slump: 0, snap: .7 },
  kai: { top: '#3E9B6E', height: 1.06, wide: 1.16, shorts: true, shoe: '#000', tempo: 1.75, size: 1, slump: 0, snap: 0 },
  noa: { top: '#8A6BD1', height: 1, wide: .96, shorts: false, shoe: '#fff', tempo: 1.2, size: .85, slump: 15, snap: .1, manner: 'limp' },
  coach: { top: '#000', height: 1.08, wide: 1.1, shorts: false, shoe: '#fff', tempo: 1, size: .9, slump: -2, snap: .4 },
};

/** Everything that makes a posture. Angles in degrees. */
export interface Pose {
  x: number; z: number; y: number; yaw: number;
  tilt: number;          // the whole body: 90 flat on its front, -90 flat on its back
  roll: number;
  hip: number; back: number;     // hip height, and how far the hips are pushed back
  pitch: number; side: number; twist: number;   // the torso from the hips
  headYaw: number; headPitch: number; headRoll: number;
  footL: V3; footR: V3; handL: V3; handR: V3;
  knees: number;         // 0 knees point ahead, 1 out to the sides
  heel: number;          // 1 up on the toes, -1 toes up, soles against something in front
}

export const STAND: Pose = {
  x: 0, z: 0, y: 0, yaw: 0, tilt: 0, roll: 0, hip: 73, back: 0, pitch: 0, side: 0, twist: 0, headYaw: 0, headPitch: 0, headRoll: 0,
  footL: [10, 4, 0], footR: [-10, 4, 0], handL: [25, 58, 4], handR: [-25, 58, 4], knees: .15, heel: 0,
};

const THIGH = 34, SHIN = 34, TORSO = 42, UPPER = 27, FORE = 26, NECK = 31;

export interface TorsoFrame { hip: V3; up: V3; fwd: V3; left: V3 }

export function torsoOf(p: Pose): TorsoFrame {
  const a = p.pitch * DEG, s = p.side * DEG, t = p.twist * DEG;
  const up: V3 = unit([Math.sin(s), Math.cos(a) * Math.cos(s), Math.sin(a)]);
  const left0: V3 = [Math.cos(t), 0, -Math.sin(t)];
  const left = unit(sub(left0, [up[0] * dot(left0, up), up[1] * dot(left0, up), up[2] * dot(left0, up)]));
  const fwd: V3 = [left[1] * up[2] - left[2] * up[1], left[2] * up[0] - left[0] * up[2], left[0] * up[1] - left[1] * up[0]];
  return { hip: [0, p.hip, -p.back], up, left, fwd };
}

/** A point given on the torso (left, up from the hips, ahead) in body space, so that it moves with the back. */
export function onTorso(p: Pose, q: V3): V3 {
  const f = torsoOf(p);
  return add(add(add(f.hip, f.left, q[0]), f.up, q[1]), f.fwd, q[2]);
}

function reach(from: V3, to: V3, l1: number, l2: number, pole: V3): [V3, V3] {
  let d = sub(to, from), n = len(d);
  // A cartoon arm stretches a little, or nobody with a head this big could lift a cup over it
  const long = Math.min(1.32, Math.max(1, n / (l1 + l2 - .2))); l1 *= long; l2 *= long;
  const max = l1 + l2 - .2;
  if (n > max) { d = unit(d); d = [d[0] * max, d[1] * max, d[2] * max]; n = max; }
  if (n < 6) { d = [0, -6, 0]; n = 6; }
  const dir = unit(d), along = (l1 * l1 - l2 * l2 + n * n) / (2 * n), off = Math.sqrt(Math.max(0, l1 * l1 - along * along));
  const flat = unit(sub(pole, [dir[0] * dot(pole, dir), dir[1] * dot(pole, dir), dir[2] * dot(pole, dir)]));
  return [add(add(from, dir, along), flat, off), add(from, d)];
}

export interface Body {
  hip: V3; neck: V3; head: V3; headUp: V3; headFwd: V3; left: V3; fwd: V3; up: V3; hipLeft: V3;
  armL: [V3, V3, V3]; armR: [V3, V3, V3]; legL: [V3, V3, V3]; legR: [V3, V3, V3]; toeL: V3; toeR: V3;
}

/** The joints of a pose, in the world. */
export function solve(p: Pose, look: Look): Body {
  const f = torsoOf(p), neck = add(f.hip, f.up, TORSO), w = 17 * look.wide;
  const sL = add(add(neck, f.left, w), f.up, -5), sR = add(add(neck, f.left, -w), f.up, -5);
  // Elbows point out, down and a little back, as seen from the chest. A hand reaching the opposite way would make
  // the elbow flip over, so this direction is one that no hand goes against (it used to be the way to the mouth).
  const pole = (s: number): V3 => add(add(add([0, 0, 0], f.left, .75 * s), f.up, -.6), f.fwd, -.28);
  const armL = [sL, ...reach(sL, p.handL, UPPER, FORE, pole(1))] as [V3, V3, V3];
  const armR = [sR, ...reach(sR, p.handR, UPPER, FORE, pole(-1))] as [V3, V3, V3];
  const hL: V3 = add(f.hip, [8, -2, 0]), hR: V3 = add(f.hip, [-8, -2, 0]);
  // Knees point ahead; with the feet out in front they point up, never down through the seat
  const kneeUp = (h: V3, q: V3) => .1 + Math.max(0, unit(sub(q, h))[2]) * 1.8 * Math.max(0, 1 - p.knees);
  const legL = [hL, ...reach(hL, p.footL, THIGH, SHIN, [.12 + p.knees, kneeUp(hL, p.footL), 1 - p.knees * .7])] as [V3, V3, V3];
  const legR = [hR, ...reach(hR, p.footR, THIGH, SHIN, [-.12 - p.knees, kneeUp(hR, p.footR), 1 - p.knees * .7])] as [V3, V3, V3];
  // The head: its own turn on top of the torso's
  const hy = p.headYaw * DEG, hp = p.headPitch * DEG, hr = p.headRoll * DEG;
  const fw0 = add([f.fwd[0] * Math.cos(hy), f.fwd[1] * Math.cos(hy), f.fwd[2] * Math.cos(hy)], f.left, Math.sin(hy));
  const headFwd = unit(add([fw0[0] * Math.cos(hp), fw0[1] * Math.cos(hp), fw0[2] * Math.cos(hp)], f.up, -Math.sin(hp)));
  let headUp = unit(add([f.up[0] * Math.cos(hp), f.up[1] * Math.cos(hp), f.up[2] * Math.cos(hp)], fw0, Math.sin(hp)));
  headUp = unit(add(headUp, f.left, Math.tan(hr)));
  const head = add(add(neck, f.up, 7), headUp, NECK - 7);
  const toe = (k: V3, a: V3): V3 => add(a, unit([(k[0] - a[0]) * .35, p.heel > 0 ? -.5 : -2.4 * p.heel, 1]), 9);
  const world = (q: V3): V3 => place(q, p, look), way = (q: V3): V3 => turn(q, p);
  const all = <T extends V3[]>(xs: T) => xs.map(world) as T;
  const toeL = world(toe(legL[1], legL[2])), toeR = world(toe(legR[1], legR[2]));
  return {
    hip: world(f.hip), neck: world(neck), head: world(head), headUp: way(headUp), headFwd: way(headFwd), left: way(f.left), fwd: way(f.fwd), up: way(f.up), hipLeft: way([1, 0, 0]),
    armL: all(armL), armR: all(armR), legL: all(legL), legR: all(legR), toeL, toeR,
  };
}

/** A direction in body space, in the world. */
export function turn(q: V3, p: Pose): V3 {
  const t = p.tilt * DEG, r = p.roll * DEG, y = p.yaw * DEG;
  let [a, b, c] = q;
  [b, c] = [b * Math.cos(t) - c * Math.sin(t), b * Math.sin(t) + c * Math.cos(t)];
  [a, b] = [a * Math.cos(r) + b * Math.sin(r), -a * Math.sin(r) + b * Math.cos(r)];
  return [a * Math.cos(y) + c * Math.sin(y), b, -a * Math.sin(y) + c * Math.cos(y)];
}

export function place(q: V3, p: Pose, look: Look): V3 {
  const flat = Math.min(1, Math.max(Math.abs(Math.sin(p.tilt * DEG)), Math.abs(Math.sin(p.roll * DEG))));
  const k = look.height, r = turn([q[0], q[1] - 62 * flat, q[2]], p);
  return [p.x + r[0] * k, p.y + 11 * flat + r[1] * k, p.z + r[2] * k];
}

/** World to picture: straight on, looking down a little, so that nearer things sit lower. */
export const VIEW = { depth: .3 };
export const project = (q: V3): [number, number] => [q[0], -q[1] + q[2] * VIEW.depth];

// ------------------------------------------------------------------ drawing

const n1 = (v: number) => v.toFixed(1);
const at2 = (q: V3) => { const [x, y] = project(q); return `${n1(x)} ${n1(y)}`; };
const poly = (qs: V3[], width: number, color: string) => `<polyline points="${qs.map(at2).join(' ')}" fill="none" stroke="${color}" stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round"/>`;

function hull(points: [number, number][]): [number, number][] {
  const s = [...points].sort((p, q) => p[0] - q[0] || p[1] - q[1]);
  const cross = (o: number[], a: number[], b: number[]) => (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
  const half = (list: [number, number][]) => { const h: [number, number][] = []; for (const q of list) { while (h.length > 1 && cross(h[h.length - 2], h[h.length - 1], q) <= 0) h.pop(); h.push(q); } h.pop(); return h; };
  return [...half(s), ...half(s.reverse())];
}

const INK = 'stroke="#000" stroke-linejoin="round" stroke-linecap="round"';

/** Head art on a 100 x 100 card, centred on 50, 47. Side views look right. */
const HAIR: Record<CharacterId, { front: string; side: string; back: string; beard?: string; tail?: string }> = {
  milo: {
    front: '<path d="M27 40c-2-16 8-25 24-25s25 9 22 24c-3-6-8-9-12-10-3 4-9 5-14 4 1-1 2-3 2-4-8 1-16 4-22 11z"/>',
    side: '<path d="M30 52c-7-20 1-37 21-37 13 0 21 7 21 17-6 0-9-3-11-4-3 5-9 6-13 5 0 6-2 9-5 12-2-2-6-1-6 2 0 3 2 4 3 5-3 3-7 4-10 0z"/>',
    back: '<path d="M27 44c-3-18 7-29 23-29s26 11 23 29c0 7-2 12-5 16-5 4-9 1-12 4-4-3-8-3-12 0-3-3-7 0-12-4-3-4-5-9-5-16z"/><path d="M50 24c-6 1-9 5-9 10M54 25c5 2 7 6 6 11" fill="none" stroke="#fff" stroke-width="1.600" stroke-linecap="round"/>',
  },
  rhea: {
    front: '<path d="M27 44c-3-18 7-30 23-30s26 12 23 30c-3-10-8-15-14-17-10 1-24 3-32 17z"/>',
    tail: '<path d="M66 20c14-9 22 2 19 14-2 9-1 15 4 20-12-1-17-10-15-19 1-7-1-11-8-15z"/>',
    side: '<path d="M30 50c-6-20 3-36 21-36 13 0 20 7 21 19-8-2-14-5-19-5-1 9-5 16-10 20-4 3-9 5-13 2z"/><path d="M34 24c-14-8-24 2-22 16 1 11-1 18-8 23 15 1 22-9 21-20-1-8 2-12 9-19z"/>',
    back: '<path d="M27 44c-3-18 7-30 23-30s26 12 23 30c0 7-2 12-6 16-10 4-24 4-34 0-4-4-6-9-6-16z"/><path d="M50 34c-11 6-15 30-9 52 3 9 15 9 18 0 6-22 2-46-9-52z" stroke="#fff" stroke-width="3"/><rect x="42" y="29" width="16" height="8" rx="4" fill="#D9563F" stroke="#000" stroke-width="2.200"/>',
  },
  juno: {
    front: '<circle cx="34" cy="28" r="12"/><circle cx="48" cy="20" r="13"/><circle cx="64" cy="26" r="13"/><circle cx="25" cy="42" r="10"/><circle cx="75" cy="41" r="10"/><circle cx="24" cy="55" r="7"/><circle cx="76" cy="55" r="7"/><path d="M33 40c5-8 28-9 34 0v8H33z" fill="#fff"/>',
    side: '<circle cx="34" cy="26" r="13"/><circle cx="50" cy="19" r="13"/><circle cx="64" cy="24" r="10"/><circle cx="26" cy="41" r="13"/><circle cx="31" cy="56" r="11"/><circle cx="42" cy="38" r="11"/>',
    back: '<circle cx="34" cy="28" r="13"/><circle cx="50" cy="21" r="14"/><circle cx="66" cy="28" r="13"/><circle cx="26" cy="43" r="12"/><circle cx="74" cy="43" r="12"/><circle cx="30" cy="58" r="11"/><circle cx="70" cy="58" r="11"/><circle cx="50" cy="60" r="14"/><circle cx="50" cy="42" r="20"/><path d="M34 30q5-7 11-3M54 22q8-2 11 5M30 46q3-7 10-5M48 40q7-6 13 0M66 48q6-3 9 3M40 58q6-6 12-1M58 62q6-4 10 0" fill="none" stroke="#fff" stroke-width="1.600" stroke-linecap="round"/>',
  },
  kai: {
    front: '<path d="M29 38c0-14 9-22 21-22s21 8 21 22c-2-5-4-7-6-8-9 2-21 2-30 0-2 1-4 3-6 8z"/>',
    beard: '<path d="M29 52c1 16 10 24 21 24s20-8 21-24c-3 6-6 7-9 6-7-4-17-4-24 0-3 1-6 0-9-6z"/>',
    side: '<path d="M31 48c-5-19 3-32 20-32 12 0 19 6 20 15-9 1-17 0-22-2 0 7-3 10-6 12-1 6-6 9-12 7z"/><path d="M45 50c1 5 5 8 11 7 5-1 11-1 15 0 1 11-6 20-16 20-9 0-13-12-10-27z"/>',
    back: '<path d="M28 46c-3-19 7-30 22-30s25 11 22 30c-1 5-3 8-5 10-9 3-25 3-34 0-2-2-4-5-5-10z"/><path d="M44 26q-6 3-8 9M52 58v3M46 57v3M58 57v3" fill="none" stroke="#fff" stroke-width="1.400" stroke-linecap="round"/>',
  },
  noa: {
    front: '<path d="M25 72c-5-20-6-58 25-58s30 38 25 58c-3 1-6 1-8 0 4-14 4-28-1-37-8 0-18-3-24-9-5 8-11 14-10 28 0 7 1 13 2 18-3 1-6 1-9 0z"/>',
    side: '<path d="M26 74c-8-22-6-60 25-60 14 0 20 8 21 19-7 0-13-2-18-6-1 14-5 30-5 47-7 3-17 3-23 0z"/>',
    back: '<path d="M25 74c-6-22-6-60 25-60s31 38 25 60c-14 4-36 4-50 0z"/><path d="M40 72c-2-10-2-18-1-26M60 72c2-10 2-18 1-26" fill="none" stroke="#fff" stroke-width="1.6"/>',
  },
  coach: {
    front: '<path d="M27 36c0-14 10-21 23-21s23 7 23 21z"/><path d="M24 37q26-8 52 0" fill="none" stroke="#000" stroke-width="5" stroke-linecap="round"/>',
    side: '<path d="M29 37c0-14 9-22 22-22s21 8 21 20z"/><path d="M64 32h20c3 0 3 6 0 6H62z"/>',
    back: '<path d="M29 40h42c0 9-2 14-5 18-9 3-23 3-32 0-3-4-5-9-5-18z"/><path d="M26 43c-2-18 9-28 24-28s26 10 24 28q-24 5-48 0z"/><path d="M50 16v13M27 38q10 2 14 2M73 38q-10 2-14 2M41 41c0-13 18-13 18 0" fill="none" stroke="#fff" stroke-width="1.800" stroke-linecap="round"/>',
  },
};

const eye = (x: number, y: number, face: Face, blink: boolean, dir = 0) => {
  if (face === 'dizzy') return `<path d="M${x - 3.4} ${y - 3.4}l6.800 6.800m0-6.800l-6.800 6.800" fill="none" ${INK} stroke-width="2.200"/>`;
  if (blink || face === 'shut' || face === 'sleepy') return `<path d="M${x - 3.6} ${y + .5}q3.600 ${face === 'sleepy' ? 1 : 3} 7.200 0" fill="none" ${INK} stroke-width="2.200"/>`;
  if (face === 'happy' || face === 'proud') return `<path d="M${x - 3.6} ${y + 1.5}q3.600-5 7.200 0" fill="none" ${INK} stroke-width="2.300"/>`;
  if (face === 'strain') return `<path d="M${x - 3.4} ${y - 3}l${dir < 0 ? '6.800 3-6.800 3' : '0 0'}" fill="none" ${INK} stroke-width="2.200"/>` + (dir < 0 ? '' : `<path d="M${x + 3.4} ${y - 3}l-6.800 3 6.800 3" fill="none" ${INK} stroke-width="2.200"/>`);
  if (face === 'shock') return `<circle cx="${x}" cy="${y}" r="5" fill="#fff" ${INK} stroke-width="2"/><circle cx="${x}" cy="${y}" r="1.700"/>`;
  if (face === 'deadpan') return `<path d="M${x - 4} ${y - 2}h8" ${INK} stroke-width="2.200"/><circle cx="${x}" cy="${y + .6}" r="2.100"/>`;
  if (face === 'suspicious') return `<path d="M${x - 4} ${y - 1.5}h8" ${INK} stroke-width="2"/><circle cx="${x + 1.8}" cy="${y + .8}" r="2"/>`;
  return `<circle cx="${x}" cy="${y}" r="2.300"/>`;
};
const brow = (x: number, y: number, face: Face, dir: number) => face === 'sad' ? `<path d="M${x - 4} ${y - 8 + (dir < 0 ? 2 : -1)}l8 ${dir < 0 ? -3 : 3}" ${INK} stroke-width="2"/>`
  : face === 'focus' ? `<path d="M${x - 4} ${y - 7 + (dir < 0 ? -1.500 : 1)}l8 ${dir < 0 ? 2.500 : -2.500}" ${INK} stroke-width="2.200"/>` : '';

const MOUTHS: Record<Face, string> = {
  calm: 'M-6 0q6 3 12 0', happy: 'M-8-2q8 11 16 0z', proud: 'M-6 0q7 5 13-2', shock: 'M-3.500 1a3.500 4.500 0 1 0 7 0a3.500 4.500 0 1 0-7 0z', strain: 'M-7-1h14v5h-14zM-2-1v5M3-1v5',
  deadpan: 'M-5 0h10', sleepy: 'M-3 1q3 3 6 0', sad: 'M-6 3q6-5 12 0', dizzy: 'M-7 1q2-4 4 0t4 0 4 0', shut: 'M-5 1q5 2 10 0', suspicious: 'M-5 1l10-2', focus: 'M-4 0h8',
};
const REST_MOUTH: Partial<Record<CharacterId, Face>> = { rhea: 'deadpan', juno: 'happy' };
const mouth = (k: CharacterId, x: number, y: number, face: Face, open: number, s = 1) => {
  const kind = face === 'calm' ? REST_MOUTH[k] ?? 'calm' : face, light = k === 'kai' ? '#fff' : '#000';
  if (open > .25) return `<ellipse cx="${x}" cy="${y + 1}" rx="${n1(4.500 * s)}" ry="${n1(1.500 + open * 4)}" fill="#fff" stroke="${light === '#fff' ? '#000' : '#000'}" stroke-width="2.200"/>`;
  return `<path transform="translate(${x} ${y}) scale(${s} 1)" d="${MOUTHS[kind]}" fill="${/z$/.test(MOUTHS[kind]) || kind === 'strain' ? '#fff' : 'none'}" stroke="${kind === 'strain' || kind === 'happy' || kind === 'shock' ? '#000' : light}" stroke-width="2.200" stroke-linecap="round" stroke-linejoin="round"/>`;
};

/** A white edge under dark hair, so that it does not melt into dark clothes, legs or iron behind it. */
const halo = (k: CharacterId, view: 'front' | 'side' | 'back', as = (art: string) => art) => `<g stroke="#fff" stroke-width="4.500" stroke-linejoin="round">${as(HAIR[k][view].replace(/ (fill|stroke|stroke-width|stroke-linecap)="[^"]*"/g, ''))}</g>`;

export type Wear = 'sunglasses' | 'blindfold' | 'chicken_hat' | 'headset' | 'towel_head' | 'paper_hat';
const HEN = '<path d="M36 16c-6-8 2-14 6-9 1-9 11-9 11 0 6-6 13 0 7 9z" fill="#D9563F" stroke="#000" stroke-width="2"/><path d="M26 32c2-22 46-22 48 0z" fill="#fff" stroke="#000" stroke-width="2.400"/>';
const BLIND = { front: '<path d="M29 38q21-6 42 0v13q-21 6-42 0z" fill="#fff" stroke="#000" stroke-width="2.400" stroke-linejoin="round"/><path d="M31 47q19 5 38 0" fill="none" stroke="#3E7BFA" stroke-width="2"/>', side: '<path d="M30 40q20-3 44-1l2 11q-24 4-45 2z" fill="#fff" stroke="#000" stroke-width="2.400" stroke-linejoin="round"/><path d="M31 48q22 2 44-1" fill="none" stroke="#3E7BFA" stroke-width="2"/><path d="M31 46l-13 8 4 6 11-9z" fill="#fff" stroke="#000" stroke-width="2.200" stroke-linejoin="round"/>' };
const PAPER = '<path d="M22 30L50 2l28 28q-28-8-56 0z" fill="#fff" stroke="#000" stroke-width="2.400" stroke-linejoin="round"/><path d="M50 2L44 26" stroke="#000" stroke-width="1.600"/>';

export function headArt(k: CharacterId, view: 'front' | 'side' | 'back', face: Face, o: { dx?: number; dy?: number; bow?: number; blink?: boolean; open?: number; wear?: Wear[] } = {}): string {
  const dx = o.dx ?? 0, dy = o.dy ?? 0, wear = o.wear ?? [], hat = wear.includes('chicken_hat'), blink = !!o.blink, open = o.open ?? 0;
  const over = (wear.includes('blindfold') ? view === 'side' ? BLIND.side : BLIND.front : '') + (hat ? HEN : '') + (wear.includes('paper_hat') ? PAPER : '');
  if (view === 'back') {
    return halo(k, 'back') + (k === 'noa' || k === 'juno' ? '' : `<ellipse cx="29" cy="48" rx="4" ry="6" fill="#fff" ${INK} stroke-width="2.200"/><ellipse cx="71" cy="48" rx="4" ry="6" fill="#fff" ${INK} stroke-width="2.200"/>`) + `<path d="M30 42c0-14 8-22 20-22s20 8 20 22c0 20-8 31-20 31S30 62 30 42z" fill="#fff" ${INK} stroke-width="2.600"/>${HAIR[k].back}${over}`
      + (wear.includes('headset') ? '<path d="M27 46c-4-40 50-40 46 0" fill="none" stroke="#000" stroke-width="3.500"/>' : '')
      + (wear.includes('towel_head') ? '<path d="M24 40c-2-34 54-34 52 0l2 28H22z" fill="#fff" stroke="#000" stroke-width="2.400" stroke-linejoin="round"/>' : '');
  }
  if (view === 'side') {
    return (hat ? '' : halo(k, 'side')) + `<path d="M32 44c0-15 8-24 20-24 11 0 18 7 19 17l1 5 5 7c1 2-1 3-4 3l0 5c0 3 0 5-1 7-1 6-8 8-16 8-14 0-24-11-24-28z" fill="#fff" ${INK} stroke-width="2.600"/>`
      + (hat ? '' : HAIR[k].side) + `<path d="M41 45c-4-3-8 1-6 6 1 3 4 4 6 2" fill="#fff" ${INK} stroke-width="2"/>`
      + eye(63, 45, face, blink, -1) + brow(63, 45, face, 1) + mouth(k, 66, 61, face, open, .6)
      + (k === 'milo' ? '<g fill="none" stroke="#000" stroke-width="2.400"><circle cx="63" cy="45" r="6.500"/><path d="M56 44L41 47"/></g>' : '')
      + (wear.includes('sunglasses') ? '<path d="M42 41h31v4c-1 7-15 7-17 0H42z" fill="#000"/>' : '') + over
      + (wear.includes('headset') ? '<path d="M44 46c-8-38 18-38 8 0" fill="none" stroke="#000" stroke-width="3.500"/><rect x="37" y="42" width="14" height="16" rx="7" fill="#8A6BD1" stroke="#000" stroke-width="2"/><path d="M46 57q8 10 22 8" fill="none" stroke="#000" stroke-width="2.200"/>' : '')
      + (wear.includes('towel_head') ? '<path d="M28 60c-10-46 46-56 48-26-14 2-22 2-24 34z" fill="#fff" stroke="#000" stroke-width="2.400" stroke-linejoin="round"/>' : '');
  }
  const ex = 8.5 * (1 - Math.abs(dx) / 40), bow = o.bow ?? 0, swing = Math.min(1, Math.max(-1, 1 - dx / 3)), tail = HAIR[k].tail;
  // Looking down shows more of the crown and brings the face lower; it never takes the face away
  const brim = k === 'coach' ? ` translate(${n1(dx * .35)} 0)` : '', crown = (art: string) => `<g transform="translate(0 14) scale(1 ${(1 + bow * (bow > 0 ? .42 : .22)).toFixed(3)}) translate(0 -14)${brim}">${art}</g>`;
  return (hat ? '' : halo(k, 'front', crown)) + (tail ? `<g transform="translate(50 0) scale(${swing.toFixed(3)} 1) translate(-50 0)">${tail}</g>` : '') + `<path d="M30 42c0-14 8-22 20-22s20 8 20 22c0 20-8 33-20 33S30 62 30 42z" fill="#fff" ${INK} stroke-width="2.600"/>${!hat && k === 'juno' ? crown(HAIR[k].front) : ''}`
    + `<g transform="translate(${n1(dx)} ${n1(dy)})">${eye(50 - ex, 46, face, blink, -1)}${eye(50 + ex, 46, face, blink, 1)}${brow(50 - ex, 46, face, -1)}${brow(50 + ex, 46, face, 1)}`
    + `<path d="M${50 + dx * .15} 48l${dx > 3 ? 2.500 : -2} 6h${dx > 3 ? -3 : 3}" fill="none" ${INK} stroke-width="1.800"/>${HAIR[k].beard ? `<g transform="translate(${n1(-dx * .6)} ${n1(-dy * .5)})">${HAIR[k].beard}</g>` : ''}${mouth(k, 50, 61, face, open)}`
    + (k === 'milo' ? `<g fill="none" stroke="#000" stroke-width="2.400"><circle cx="${50 - ex - .5}" cy="46" r="6.500"/><circle cx="${50 + ex + .5}" cy="46" r="6.500"/><path d="M47.500 45h5"/></g>` : '')
    + (wear.includes('sunglasses') ? '<path d="M31 41h38v4c0 6-14 7-17 0h-4c-3 7-17 6-17 0z" fill="#000"/>' : '') + '</g>' + (hat || k === 'juno' ? '' : crown(HAIR[k].front)) + over
    + (wear.includes('headset') ? '<path d="M28 46c-4-40 48-40 44 0" fill="none" stroke="#000" stroke-width="3.500"/><rect x="22" y="42" width="8" height="14" rx="4" fill="#8A6BD1" stroke="#000" stroke-width="2"/><rect x="70" y="42" width="8" height="14" rx="4" fill="#8A6BD1" stroke="#000" stroke-width="2"/><path d="M27 56c2 10 8 12 14 12" fill="none" stroke="#000" stroke-width="2.200"/>' : '')
    + (wear.includes('towel_head') ? '<path d="M24 72c-6-66 58-66 52 0l-9-2c4-40-38-40-34 0z" fill="#fff" stroke="#000" stroke-width="2.400" stroke-linejoin="round"/>' : '');
}

/** A round portrait, for chat lists and bubbles. */
export function portrait(k: CharacterId, face: Face = 'calm'): string {
  return `<svg viewBox="0 0 100 100" aria-hidden="true"><rect width="100" height="100" fill="#f3f3f3"/><path d="M12 108c0-20 15-28 38-28s38 8 38 28z" fill="${LOOKS[k].top}" stroke="#000" stroke-width="2.600"/><path d="M42 68v14q8 7 16 0V68" fill="#fff" stroke="#000" stroke-width="2.600"/>${headArt(k, 'front', face)}</svg>`;
}

export interface Part { z: number; svg: string }

/** The body as parts with a depth, so that a hand in front of the chest is drawn over it and one behind is not. */
export function drawBody(k: CharacterId, b: Body, face: Face, o: { blink?: boolean; open?: number; wear?: Wear[]; cape?: boolean; medal?: boolean; apron?: boolean } = {}): Part[] {
  const look = LOOKS[k], s = look.height, parts: Part[] = [];
  const zOf = (...q: V3[]) => q.reduce((m, p) => m + p[2], 0) / q.length;
  const mid = zOf(b.hip, b.neck);
  const arm = (j: [V3, V3, V3], id: string) => {
    const z = Math.max(zOf(j[1], j[2]), zOf(j[1], j[1], j[2]));
    parts.push({ z: z + (z > mid ? 9 : -9), svg: poly(j, 13 * s, '#000') + poly([j[0], j[1]], 8 * s, look.top) + poly([j[1], j[2]], 8 * s, '#fff') + `<circle cx="${n1(j[2][0])}" cy="${n1(project(j[2])[1])}" r="${n1(5.200 * s)}" fill="#fff" ${INK} stroke-width="2.400" data-h="${id}"/>` });
  };
  const leg = (j: [V3, V3, V3], toe: V3) => {
    // A thin white edge keeps one dark leg apart from the other
    const edge = `<polyline points="${[mix3(j[0], j[1], .4), j[1], j[2]].map(at2).join(' ')}" fill="none" stroke="#fff" stroke-width="${n1(18.500 * s)}" stroke-linejoin="round"/>`;
    const ankle = j[2], body = edge + poly(j, 14.500 * s, '#000') + (look.shorts ? poly([mix3(j[0], j[1], .72), j[1], j[2]], 9 * s, '#fff') : '');
    // A leg that hangs from the hip starts under the shirt; only a raised thigh comes in front of it
    const z = zOf(...j) - 1, hangs = project(j[1])[1] > project(j[0])[1] + 6;
    parts.push({ z: hangs ? Math.min(z, mid - 3 + (z - mid) * .02) : z, svg: body + poly([ankle, toe], 12 * s, '#000') + poly([ankle, toe], 7 * s, look.shoe) });
  };
  leg(b.legL, b.toeL); leg(b.legR, b.toeR);
  // The torso is whatever two rings, one at the hips and one at the shoulders, cover from here
  const ring = (c: V3, left: V3, w: number, d: number) => Array.from({ length: 12 }, (_, i) => { const a = i * 30 * DEG; return project(add(add(c, left, Math.cos(a) * w * s), b.fwd, Math.sin(a) * d * s)); });
  const shape = hull([...ring(add(b.neck, b.up, -2 * s), b.left, 12.500 * look.wide, 7), ...ring(add(b.neck, b.up, -9 * s), b.left, 17 * look.wide, 10), ...ring(add(b.hip, b.up, 1 * s), b.hipLeft, 14.500 * look.wide, 10)]);
  const outline = `<polygon points="${shape.map(q => q.map(n1).join()).join(' ')}" fill="${look.top}" ${INK} stroke-width="${n1(5 * s)}"/><polygon points="${shape.map(q => q.map(n1).join()).join(' ')}" fill="${look.top}"/>`;
  const seat = `<polygon points="${hull([...ring(b.hip, b.hipLeft, 14 * look.wide, 10), ...ring(add(b.hip, b.up, -7 * s), b.hipLeft, 12, 8)]).map(q => q.map(n1).join()).join(' ')}" fill="#000" ${INK} stroke-width="4"/>`;
  parts.push({ z: mid - 2, svg: seat }, { z: mid, svg: outline });
  if (o.cape) {
    const from = add(b.neck, b.fwd, -9 * s), w = 15, q = (l: number, u: number, f: number) => at2(add(add(add(from, b.left, l * s), b.up, u * s), b.fwd, f * s));
    parts.push({ z: mid + (b.fwd[2] > 0 ? -12 : 12), svg: `<path d="M${q(-w, -2, 0)}L${q(-30, -62, -16)}L${q(0, -56, -20)}L${q(30, -62, -16)}L${q(w, -2, 0)}z" fill="#fff" ${INK} stroke-width="2.600"/>` });
  }
  if (o.apron) {
    const q = (l: number, u: number, f: number) => at2(add(add(add(b.hip, b.hipLeft, l * s), b.up, u * s), b.fwd, f * s));
    parts.push({ z: mid + (b.fwd[2] > -.3 ? 3 : -9), svg: `<path d="M${q(-14, 6, 9)}L${q(-17, -34, 13)}L${q(17, -34, 13)}L${q(14, 6, 9)}z" fill="#fff" ${INK} stroke-width="2.600"/>` });
  }
  if (o.medal && b.fwd[2] > -.3) {
    const q = (l: number, u: number, f: number) => project(add(add(add(b.neck, b.left, l * s), b.up, u * s), b.fwd, f * s)), [mx, my] = q(0, -26, 12);
    parts.push({ z: mid + 2, svg: `<path d="M${q(-9, -2, 6).map(n1).join(' ')}L${n1(mx)} ${n1(my)}L${q(9, -2, 6).map(n1).join(' ')}" fill="none" stroke="#D9563F" stroke-width="4"/><circle cx="${n1(mx)}" cy="${n1(my + 5)}" r="8" fill="#F2B84B" stroke="#000" stroke-width="2.200"/>` });
  }
  // Which side of the head is towards us follows from its ear, so a head bent to the floor is still a profile
  const f = b.headFwd, h = b.headUp, ear = h[0] * f[1] - h[1] * f[0];
  // Bending down towards us shows the crown over a lowered face; only a head that is turned away shows its back
  const away = f[2] < -.3 ? h[2] < .5 : f[2] < .3 && h[2] < -.5 && f[1] < 0;
  const view = Math.abs(ear) > .62 ? 'side' : away ? 'back' : 'front', flip = view === 'side' && ear > 0 ? -1 : 1;
  // With the crown towards us "up" on the card is away from the chin, so the head does not spin as it passes
  const ux = h[0] - h[2] * f[0], uy = -h[1] + h[2] * VIEW.depth + h[2] * f[1], angle = Math.hypot(ux, uy) > .12 ? Math.atan2(ux, -uy) / DEG : 0;
  const ca = Math.cos(angle * DEG), sa = Math.sin(angle * DEG), px = f[0] * ca - f[1] * sa, py = -f[0] * sa - f[1] * ca;
  const [hx, hy] = project(b.head), scale = .84 * s;
  const neck = poly([add(b.neck, b.up, -3 * s), mix3(b.neck, b.head, .5)], 13 * s, '#000') + poly([add(b.neck, b.up, -3 * s), mix3(b.neck, b.head, .5)], 8 * s, '#fff');
  // The neck always goes just under the head: leaning back, it used to be drawn over the face
  const over = mid + (b.up[2] > .3 ? 16 : b.up[2] < -.3 ? -6 : 5);
  parts.push({ z: over - 1, svg: neck });
  parts.push({ z: over, svg: `<g transform="translate(${n1(hx)} ${n1(hy)}) rotate(${n1(angle)}) scale(${n1(scale * flip * 100)}e-2 ${n1(scale * 100)}e-2) translate(-50 -47)">${headArt(k, view, face, { ...o, dx: view === 'front' ? px * 15 : 0, dy: view === 'front' ? Math.max(-9, Math.min(12, py * 13)) : 0, bow: view === 'front' ? Math.max(-1, Math.min(1, py)) * Math.min(1, Math.abs(py) * 1.2) : 0 })}</g>` });
  arm(b.armL, 'l'); arm(b.armR, 'r');
  return parts;
}
