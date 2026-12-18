/**
 * A drawn figure for exercise demos: our own animation, not footage or third-party artwork.
 *
 * Each exercise is a rest pose and a work pose; the figure moves between them at the exercise's
 * own tempo. A pose only says where the hips, torso, hands and feet are: knees and elbows follow by
 * two-bone inverse kinematics, so feet stay planted and hands stay on the bar. Segment lengths are
 * standard anthropometric proportions of height (Winter, Biomechanics and Motor Control of Human
 * Movement, table 4.1).
 *
 * Units are body heights: the floor is y = 0 and a standing figure's head top is at about 1.0.
 * Side views face +x. Angles are in degrees: for the torso 0 is upright and 90 leans fully forward;
 * for a limb segment 0 points straight down and 90 points forward (+x).
 */

export type Vec = [number, number];

/** One arm or leg: reach for a point (knee/elbow found by IK), or set both segment angles. */
export interface Limb {
  /** Where the hand or ankle goes, in the world, or offset from the shoulder/hip along the torso when rel is set. */
  to?: Vec;
  rel?: 'shoulder' | 'hip';
  /** Which side the knee or elbow goes: +1 counter-clockwise of the line to the target. */
  bend?: 1 | -1;
  /** Absolute angles of the upper and lower segment (or relative to the torso when frame is 'torso'). */
  a?: [number, number];
  frame?: 'torso';
  /** Projected lengths, for a segment pointing partly at the viewer. */
  scale?: [number, number];
  /** A straight limb from the joint to the target, whatever the distance (an arm pointing at the viewer). */
  straight?: boolean;
  /** Absolute angle of the foot (heel to toe is this angle + 180), for feet not flat on the floor. */
  foot?: number;
  /** A straight hanging arm: the hand stays on the vertical through the target, as low as the arm reaches. */
  hang?: boolean;
  /** The limb works out of the picture's plane (elbows out under a bar on the back), so it can look bent backwards. */
  outOfPlane?: boolean;
}

export interface Pose {
  hip: Vec;
  torso: number;
  /** Head tilt from the torso line: positive nods forward. */
  head?: number;
  /** A bent-over figure seen from the front: how long the torso looks. */
  torsoScale?: number;
  /** Heels raised, for feet on the floor (calf raises). */
  heel?: number;
  legs: { near: Limb; far?: Limb };
  arms: { near: Limb; far?: Limb };
}

/** A place on the figure or its load. */
export type Anchor = 'hands' | 'back' | 'chest' | 'hips' | 'ankle' | 'heel' | 'toe';

export type Gear =
  | { k: 'plate' | 'db' | 'kb'; at: Anchor }
  | { k: 'bench'; x: number; w: number; h: number; angle?: number; back?: number }
  | { k: 'box'; x: number; w: number; h: number }
  | { k: 'cable' | 'band'; from: Vec; to?: Anchor }
  | { k: 'bandBetween' }
  | { k: 'bar'; at: Vec }
  | { k: 'post'; x: number; h: number }
  | { k: 'pad'; a: Vec; b: Vec }
  | { k: 'roller' | 'slider' | 'handle'; at: Anchor }
  | { k: 'footplate' } // a leg-press sled under the soles
  | { k: 'yoke'; post: number }; // machine pads on the shoulders, on a lever from a column at x = post

/** A point to draw a cue from: a joint of the near side, the load, or the middle of the foot. */
export type Ref = 'hip' | 'neck' | 'head' | 'shoulder' | 'elbow' | 'hand' | 'knee' | 'ankle' | 'midfoot' | 'load' | 'chin' | 'farKnee';

export type Bilingual = { en: string; zh: string };

/** A teaching line drawn over the figure, with the sentence it stands for. */
export type Cue = (
  | { k: 'plumb'; at: Ref } // a vertical line through this point at rest: the bar stays on it
  | { k: 'trace'; at: Ref } // the path this point takes over a rep
  | { k: 'level'; at: Ref; pose?: 'rest' | 'work' } // a horizontal line at this point's height
  | { k: 'line'; from: Ref; to: Ref } // a straight line between two points, drawn each frame
  | { k: 'pin'; at: Ref } // a joint that stays still
) & { text: Bilingual };

export type Muscle =
  | 'quads' | 'glutes' | 'hamstrings' | 'calves' | 'chest' | 'lats' | 'upper_back' | 'front_delts' | 'side_delts'
  | 'rear_delts' | 'biceps' | 'triceps' | 'forearms' | 'abs' | 'obliques';

export interface Demo {
  view?: 'side' | 'front';
  rest: Pose;
  work: Pose;
  /** How a rep starts from the rest pose: lowering (squat), lifting (curl), or a hold (plank). */
  first: 'lower' | 'lift' | 'hold';
  gear?: Gear[];
  cues?: Cue[];
  /** The two sides take turns (lunges, dead bugs). */
  alt?: boolean;
}

/** Where everything is in one frame. */
export interface Figure {
  view: 'side' | 'front';
  hip: Vec;
  neck: Vec;
  head: Vec;
  torso: number;
  torsoScale: number;
  near: Side;
  far: Side;
}

export interface Side {
  shoulder: Vec;
  elbow: Vec;
  hand: Vec;
  hip: Vec;
  knee: Vec;
  ankle: Vec;
  heel: Vec;
  toe: Vec;
}

/** Segment lengths as a share of height. */
export const BODY = {
  torso: 0.288, // hip joint to shoulder joint: 0.818 - 0.530
  neck: 0.05,
  headR: 0.062,
  upperArm: 0.186,
  forearm: 0.19, // elbow to the middle of the grip: forearm 0.146 + half the hand
  thigh: 0.245, // 0.530 - 0.285
  shin: 0.246, // 0.285 - 0.039
  ankle: 0.039,
  heel: 0.035,
  toe: 0.115,
  shoulderHalf: 0.115,
  hipHalf: 0.08,
};

// ------------------------------------------------------------------ geometry

const rad = (d: number) => (d * Math.PI) / 180;
export const add = (a: Vec, b: Vec): Vec => [a[0] + b[0], a[1] + b[1]];
export const sub = (a: Vec, b: Vec): Vec => [a[0] - b[0], a[1] - b[1]];
export const mul = (a: Vec, s: number): Vec => [a[0] * s, a[1] * s];
export const len = (a: Vec) => Math.hypot(a[0], a[1]);
const unit = (a: Vec): Vec => mul(a, 1 / (len(a) || 1));
/** Counter-clockwise perpendicular. */
const ccw = (a: Vec): Vec => [-a[1], a[0]];

/** The direction of a limb segment at this angle: 0 down, 90 forward. */
export function dir(deg: number): Vec {
  return [Math.sin(rad(deg)), -Math.cos(rad(deg))];
}

/** The torso's direction, hip to neck: 0 up, 90 forward. */
export function up(deg: number): Vec {
  return [Math.sin(rad(deg)), Math.cos(rad(deg))];
}

/** A vector given in the torso's frame (x forward of the torso, y along it) in the world. */
export function alongTorso(torso: number, v: Vec): Vec {
  const c = Math.cos(rad(torso));
  const s = Math.sin(rad(torso));
  return [v[0] * c + v[1] * s, -v[0] * s + v[1] * c];
}

/** Two-bone IK: the middle joint and the end, reaching from root towards target. */
export function reach(root: Vec, target: Vec, l1: number, l2: number, bend: number): [Vec, Vec] {
  const d = sub(target, root);
  const dist = len(d) || 1e-6;
  const span = Math.min(Math.max(dist, Math.abs(l1 - l2) + 1e-6), l1 + l2 - 1e-6);
  const u = mul(d, 1 / dist);
  const along = (l1 * l1 + span * span - l2 * l2) / (2 * span);
  const h = Math.sqrt(Math.max(0, l1 * l1 - along * along));
  return [add(add(root, mul(u, along)), mul(ccw(u), h * bend)), add(root, mul(u, span))];
}

/** Where an IK limb's target is, in the world, for a pose (undefined for limbs set by angles). */
export function targetOf(l: Limb, pose: Pose, shoulder: Vec): Vec | undefined {
  if (!l.to || l.a) return undefined;
  return l.rel ? add(l.rel === 'shoulder' ? shoulder : pose.hip, alongTorso(pose.torso, l.to)) : l.to;
}

function limb(root: Vec, l: Limb, l1: number, l2: number, pose: Pose, neck: Vec, mirror: boolean): [Vec, Vec] {
  if (l.a) {
    const s = l.scale ?? [1, 1];
    const sign = mirror ? -1 : 1;
    let d1 = dir(l.a[0] * sign);
    let d2 = dir(l.a[1] * sign);
    if (l.frame === 'torso') {
      d1 = alongTorso(pose.torso, d1);
      d2 = alongTorso(pose.torso, d2);
    }
    const mid = add(root, mul(d1, l1 * s[0]));
    return [mid, add(mid, mul(d2, l2 * s[1]))];
  }
  let target = targetOf(l, pose, neck) ?? add(root, [0, -(l1 + l2)]);
  if (mirror) {
    target = [2 * pose.hip[0] - target[0], target[1]];
  }
  if (l.straight) {
    return [mul(add(root, target), 0.5), target];
  }
  if (l.hang) {
    const full = (l1 + l2) * 0.996;
    const dx = Math.min(Math.abs(target[0] - root[0]), full);
    target = [target[0], root[1] - Math.sqrt(full * full - dx * dx)];
  }
  return reach(root, target, l1, l2, (l.bend ?? 1) * (mirror ? -1 : 1));
}

/** The heel and toe: flat on the floor (heel raised by pose.heel), at a set angle, or square to the shin. */
function foot(knee: Vec, ankle: Vec, l: Limb, pose: Pose, front: boolean, side: number): [Vec, Vec] {
  if (front) {
    return [add(ankle, [-0.012 * side, -BODY.ankle]), add(ankle, [0.045 * side, -BODY.ankle])];
  }
  if (l.foot != null) {
    return [add(ankle, mul(dir(l.foot), BODY.heel)), add(ankle, mul(dir(l.foot + 180), BODY.toe))];
  }
  if (ankle[1] <= 0.13) {
    const lift = rad(-(pose.heel ?? 0));
    const rot = (v: Vec): Vec => [v[0] * Math.cos(lift) - v[1] * Math.sin(lift), v[0] * Math.sin(lift) + v[1] * Math.cos(lift)];
    return [add(ankle, rot([-BODY.heel, -BODY.ankle])), add(ankle, rot([BODY.toe, -BODY.ankle]))];
  }
  const u = unit(sub(ankle, knee));
  return [add(ankle, mul(u, BODY.ankle * 0.6)), add(ankle, mul(ccw(u), BODY.toe))];
}

/** Every joint in one pose. */
export function figure(pose: Pose, view: 'side' | 'front' = 'side'): Figure {
  const front = view === 'front';
  const torsoScale = pose.torsoScale ?? 1;
  const neck = add(pose.hip, mul(up(pose.torso), BODY.torso * torsoScale));
  const head = add(neck, mul(up(pose.torso + (pose.head ?? 0)), (BODY.neck + BODY.headR) * (front ? torsoScale : 1)));
  const across = alongTorso(pose.torso, [1, 0]);

  const side = (which: 'near' | 'far'): Side => {
    const sign = which === 'near' ? 1 : -1;
    const shoulder: Vec = front ? add(neck, mul(across, BODY.shoulderHalf * sign)) : neck;
    const hip: Vec = front ? add(pose.hip, mul(across, BODY.hipHalf * sign)) : pose.hip;
    const armSpec = (which === 'far' ? pose.arms.far : undefined) ?? pose.arms.near;
    const [elbow, hand] = limb(shoulder, armSpec, BODY.upperArm, BODY.forearm, pose, neck, front && which === 'far' && !pose.arms.far);
    const legSpec = (which === 'far' ? pose.legs.far : undefined) ?? pose.legs.near;
    const [knee, ankle] = limb(hip, legSpec, BODY.thigh, BODY.shin, pose, neck, front && which === 'far' && !pose.legs.far);
    const [heel, toe] = foot(knee, ankle, legSpec, pose, front, sign);
    return { shoulder, elbow, hand, hip, knee, ankle, heel, toe };
  };
  return { view, hip: pose.hip, neck, head, torso: pose.torso, torsoScale, near: side('near'), far: side('far') };
}

// ------------------------------------------------------------------ motion

const ease = (x: number) => x * x * (3 - 2 * x);
const mix = (a: number, b: number, t: number) => a + (b - a) * t;
const mixVec = (a: Vec | undefined, b: Vec | undefined, t: number): Vec | undefined => (a && b ? [mix(a[0], b[0], t), mix(a[1], b[1], t)] : a ?? b);

function mixLimb(a: Limb, b: Limb, t: number): Limb {
  return {
    ...a,
    to: mixVec(a.to, b.to, t),
    a: a.a && b.a ? [mix(a.a[0], b.a[0], t), mix(a.a[1], b.a[1], t)] : a.a,
    scale: a.scale || b.scale ? (mixVec(a.scale ?? [1, 1], b.scale ?? [1, 1], t) as [number, number]) : undefined,
    foot: a.foot != null && b.foot != null ? mix(a.foot, b.foot, t) : a.foot,
  };
}

/**
 * Where the hips are between two poses. With a foot planted on the same spot in both, the hips
 * swing around it (distance and angle mixed separately), the way a hinge pushes them back or a
 * push-up rotates about the toes; a straight line would bend the knees on the way.
 */
function hipPath(a: Pose, b: Pose, t: number): Vec {
  const la = a.legs.near;
  const lb = b.legs.near;
  const planted = la.to && lb.to && !la.a && !lb.a && !la.rel && !lb.rel && !la.straight && Math.abs(la.to[0] - lb.to[0]) < 1e-6 && Math.abs(la.to[1] - lb.to[1]) < 1e-6;
  if (!planted) return mixVec(a.hip, b.hip, t) as Vec;
  const c = la.to!;
  const ra = len(sub(a.hip, c));
  const rb = len(sub(b.hip, c));
  const ta = Math.atan2(a.hip[1] - c[1], a.hip[0] - c[0]);
  let tb = Math.atan2(b.hip[1] - c[1], b.hip[0] - c[0]);
  if (tb - ta > Math.PI) tb -= 2 * Math.PI;
  if (ta - tb > Math.PI) tb += 2 * Math.PI;
  const r = mix(ra, rb, t);
  const th = mix(ta, tb, t);
  return [c[0] + r * Math.cos(th), c[1] + r * Math.sin(th)];
}

export function mixPose(a: Pose, b: Pose, t: number): Pose {
  const pair = (x: { near: Limb; far?: Limb }, y: { near: Limb; far?: Limb }) => ({
    near: mixLimb(x.near, y.near, t),
    far: x.far && y.far ? mixLimb(x.far, y.far, t) : x.far,
  });
  return {
    hip: hipPath(a, b, t),
    torso: mix(a.torso, b.torso, t),
    head: mix(a.head ?? 0, b.head ?? 0, t),
    torsoScale: mix(a.torsoScale ?? 1, b.torsoScale ?? 1, t),
    heel: mix(a.heel ?? 0, b.heel ?? 0, t),
    legs: pair(a.legs, b.legs),
    arms: pair(a.arms, b.arms),
  };
}

export function swapSides(p: Pose): Pose {
  return {
    ...p,
    legs: p.legs.far ? { near: p.legs.far, far: p.legs.near } : p.legs,
    arms: p.arms.far ? { near: p.arms.far, far: p.arms.near } : p.arms,
  };
}

/** A rep's phases in the order shown: what each is, and for how long. */
export type Phase = 'down' | 'pause' | 'up' | 'rest' | 'hold';

export function phases(demo: Demo, tempo: [number, number, number] | null): { phase: Phase; seconds: number; to: 0 | 1 }[] {
  if (demo.first === 'hold') {
    return [
      { phase: 'hold', seconds: 2.2, to: 1 },
      { phase: 'hold', seconds: 2.2, to: 0 },
    ];
  }
  const [down, pause, upward] = tempo ?? (demo.first === 'lower' ? [2, 0, 1] : [2, 0, 1]);
  const d = Math.max(down, 0.8);
  const u = Math.max(upward, 0.7);
  return demo.first === 'lower'
    ? [
        { phase: 'down', seconds: d, to: 1 },
        { phase: 'pause', seconds: Math.max(pause, 0.2), to: 1 },
        { phase: 'up', seconds: u, to: 0 },
        { phase: 'rest', seconds: 0.7, to: 0 },
      ]
    : [
        { phase: 'up', seconds: u, to: 1 },
        { phase: 'pause', seconds: 0.4, to: 1 },
        { phase: 'down', seconds: d, to: 0 },
        { phase: 'rest', seconds: Math.max(pause, 0.5), to: 0 },
      ];
}

export interface Frame {
  pose: Pose;
  rep: number;
  phase: Phase;
  /** 0 at the rest pose, 1 at the work pose. */
  amount: number;
  /** How hard the target muscles are working now, 0 to 1. */
  effort: number;
}

/** The figure at a time into the loop. */
export function frameAt(demo: Demo, tempo: [number, number, number] | null, seconds: number): Frame {
  const ph = phases(demo, tempo);
  const cycle = ph.reduce((s, p) => s + p.seconds, 0);
  const rep = Math.floor(seconds / cycle);
  let t = seconds - rep * cycle;
  let from = 0;
  let i = 0;
  for (; i < ph.length - 1 && t >= ph[i].seconds; i++) {
    t -= ph[i].seconds;
    from = ph[i].to;
  }
  const p = ph[i];
  const amount = mix(from, p.to, ease(Math.min(1, t / p.seconds)));
  let pose = mixPose(demo.rest, demo.work, amount);
  if (demo.alt && rep % 2 === 1) pose = swapSides(pose);
  const effort = p.phase === 'up' || p.phase === 'hold' ? 1 : p.phase === 'pause' ? 0.85 : p.phase === 'down' ? 0.7 : 0.35;
  return { pose, rep, phase: p.phase, amount, effort };
}

// ------------------------------------------------------------------ points

export function anchor(f: Figure, at: Anchor): Vec {
  const along = (v: Vec) => add(f.neck, alongTorso(f.torso, v));
  switch (at) {
    case 'hands':
      return f.view === 'front' ? mul(add(f.near.hand, f.far.hand), 0.5) : f.near.hand;
    case 'back':
      return along([-0.055, -0.02]);
    case 'chest':
      return along([0.13, -0.09]);
    case 'hips':
      return add(f.hip, alongTorso(f.torso, [0.1, 0.02]));
    case 'ankle':
      return f.near.ankle;
    case 'heel':
      return f.near.heel;
    case 'toe':
      return f.near.toe;
  }
}

export function point(f: Figure, ref: Ref, gear: Gear[] = []): Vec {
  switch (ref) {
    case 'hip':
      return f.hip;
    case 'neck':
    case 'shoulder':
      return f.near.shoulder;
    case 'head':
      return f.head;
    case 'chin':
      return add(f.head, mul(up(f.torso), -BODY.headR));
    case 'elbow':
      return f.near.elbow;
    case 'hand':
      return f.near.hand;
    case 'knee':
      return f.near.knee;
    case 'farKnee':
      return f.far.knee;
    case 'ankle':
      return f.near.ankle;
    case 'midfoot':
      return [(f.near.heel[0] + f.near.toe[0]) / 2, 0];
    case 'load': {
      const held = gear.find(g => g.k === 'plate' || g.k === 'db' || g.k === 'kb') as { at: Anchor } | undefined;
      return held ? anchor(f, held.at) : f.near.hand;
    }
  }
}

// ------------------------------------------------------------------ drawing

const f3 = (n: number) => Math.round(n * 1000) / 1000;
const pt = (v: Vec) => `${f3(v[0])},${f3(-v[1])}`;
const lineEl = (a: Vec, b: Vec, cls: string) => `<line class="${cls}" x1="${f3(a[0])}" y1="${f3(-a[1])}" x2="${f3(b[0])}" y2="${f3(-b[1])}"/>`;
const circleEl = (c: Vec, r: number, cls: string, extra = '') => `<circle class="${cls}" cx="${f3(c[0])}" cy="${f3(-c[1])}" r="${f3(r)}"${extra}/>`;

/** A rounded, tapering limb segment. */
function capsule(a: Vec, b: Vec, ra: number, rb: number, cls: string, extra = ''): string {
  const n = ccw(unit(sub(b, a)));
  return (
    `<path class="${cls}"${extra} d="M${pt(add(a, mul(n, ra)))} L${pt(add(b, mul(n, rb)))} ` +
    `A${f3(rb)} ${f3(rb)} 0 0 1 ${pt(sub(b, mul(n, rb)))} L${pt(sub(a, mul(n, ra)))} ` +
    `A${f3(ra)} ${f3(ra)} 0 0 1 ${pt(add(a, mul(n, ra)))}Z"/>`
  );
}

/** A smooth closed outline through points. */
function blob(points: Vec[], cls: string, extra = ''): string {
  const mids = points.map((p, i) => mul(add(p, points[(i + 1) % points.length]), 0.5));
  let d = `M${pt(mids[mids.length - 1])}`;
  points.forEach((p, i) => (d += ` Q${pt(p)} ${pt(mids[i])}`));
  return `<path class="${cls}"${extra} d="${d}Z"/>`;
}

const W = { thigh: [0.052, 0.036], shin: [0.034, 0.022], upper: [0.032, 0.025], fore: [0.024, 0.019], hand: 0.023 };

function torsoShape(f: Figure, cls: string): string {
  const s = f.torsoScale;
  const at = (x: number, y: number) => add(f.hip, alongTorso(f.torso, [x, y * BODY.torso * s]));
  if (f.view === 'front') {
    return blob([at(-0.1, -0.06), at(-0.085, 0.45), at(-0.135, 1.0), at(0, 1.05), at(0.135, 1.0), at(0.085, 0.45), at(0.1, -0.06), at(0, -0.1)], cls);
  }
  // side: glutes and lower back behind, belly and chest in front
  return blob([at(-0.085, -0.02), at(-0.06, 0.35), at(-0.08, 0.8), at(-0.045, 1.03), at(0.045, 1.02), at(0.095, 0.72), at(0.06, 0.4), at(0.07, 0.02), at(0, -0.12)], cls);
}

function sideShapes(s: Side, cls: string, front: boolean): string {
  const footPath = `<path class="${cls} md-foot" d="M${pt(s.ankle)} L${pt(s.heel)} L${pt(s.toe)}Z"/>`;
  return (
    capsule(s.hip, s.knee, W.thigh[0], W.thigh[1], cls) +
    capsule(s.knee, s.ankle, W.shin[0], W.shin[1], cls) +
    (front ? capsule(s.ankle, s.toe, 0.02, 0.018, cls) : footPath) +
    capsule(s.shoulder, s.elbow, W.upper[0], W.upper[1], cls) +
    capsule(s.elbow, s.hand, W.fore[0], W.fore[1], cls) +
    circleEl(s.hand, W.hand, cls)
  );
}

/** Where each muscle sits, drawn over the near side. */
function muscleShape(m: Muscle, f: Figure, front: boolean): string {
  const s = f.near;
  const cls = 'md-muscle';
  const onSeg = (a: Vec, b: Vec, from: number, to: number, side: number, w: number) => {
    const d = sub(b, a);
    const n = mul(ccw(unit(d)), side * w * 0.55);
    return capsule(add(add(a, mul(d, from)), n), add(add(a, mul(d, to)), n), w * 0.55, w * 0.45, cls);
  };
  const t = (x: number, y: number) => add(f.hip, alongTorso(f.torso, [x, y * BODY.torso * f.torsoScale]));
  const both = (fn: (side: Side) => string) => (front ? fn(f.near) + fn(f.far) : fn(s));
  switch (m) {
    case 'quads':
      return both(x => onSeg(x.hip, x.knee, 0.12, 0.85, front ? 0 : 1, W.thigh[0]));
    case 'hamstrings':
      return onSeg(s.hip, s.knee, 0.15, 0.85, -1, W.thigh[0]);
    case 'glutes':
      return front ? '' : blob([t(-0.09, 0.02), t(-0.07, 0.22), t(-0.02, 0.08), t(-0.04, -0.1)], cls);
    case 'calves':
      return onSeg(s.knee, s.ankle, 0.1, 0.55, -1, W.shin[0] * 1.3);
    case 'chest':
      return front ? blob([t(-0.11, 0.85), t(-0.02, 0.72), t(0.02, 0.72), t(0.11, 0.85), t(0, 0.95)], cls) : blob([t(0.03, 0.62), t(0.1, 0.72), t(0.07, 0.92), t(0.02, 0.88)], cls);
    case 'abs':
      return front ? blob([t(-0.045, 0.1), t(-0.05, 0.6), t(0.05, 0.6), t(0.045, 0.1)], cls) : blob([t(0.035, 0.1), t(0.075, 0.25), t(0.07, 0.55), t(0.03, 0.5)], cls);
    case 'obliques':
      return front ? blob([t(0.06, 0.15), t(0.09, 0.5), t(0.06, 0.55), t(0.04, 0.2)], cls) + blob([t(-0.06, 0.15), t(-0.09, 0.5), t(-0.06, 0.55), t(-0.04, 0.2)], cls) : blob([t(-0.02, 0.15), t(0.03, 0.2), t(0.02, 0.5), t(-0.03, 0.45)], cls);
    case 'lats':
      return front ? '' : blob([t(-0.075, 0.45), t(-0.085, 0.82), t(-0.03, 0.8), t(-0.03, 0.5)], cls);
    case 'upper_back':
      return front ? '' : blob([t(-0.075, 0.72), t(-0.06, 1.0), t(-0.015, 0.98), t(-0.03, 0.72)], cls);
    case 'front_delts':
    case 'side_delts':
    case 'rear_delts': {
      const off = m === 'front_delts' ? 0.6 : m === 'rear_delts' ? -0.6 : 0;
      return both(x => onSeg(x.shoulder, x.elbow, -0.05, 0.35, front ? 0 : off, W.upper[0] * 1.35));
    }
    case 'biceps':
      return both(x => onSeg(x.shoulder, x.elbow, 0.25, 0.85, front ? 0 : 1, W.upper[0]));
    case 'triceps':
      return both(x => onSeg(x.shoulder, x.elbow, 0.2, 0.85, front ? 0 : -1, W.upper[0]));
    case 'forearms':
      return onSeg(s.elbow, s.hand, 0.1, 0.7, 1, W.fore[0]);
  }
}

function gearShape(g: Gear, f: Figure): string {
  const front = f.view === 'front';
  switch (g.k) {
    case 'plate': {
      const c = anchor(f, g.at);
      if (front) {
        return lineEl(add(c, [-0.36, 0]), add(c, [0.36, 0]), 'md-shaft') +
          [-1, 1].map(s => `<rect class="md-plate" x="${f3(c[0] + s * 0.34 - 0.025)}" y="${f3(-c[1] - 0.125)}" width="0.05" height="0.25" rx="0.012"/>`).join('');
      }
      return circleEl(c, 0.125, 'md-plate-big') + circleEl(c, 0.085, 'md-plate-ring') + circleEl(c, 0.016, 'md-hub');
    }
    case 'db': {
      const dumbbell = (c: Vec, far: boolean) =>
        front
          ? `<rect class="md-plate${far ? ' md-far-gear' : ''}" x="${f3(c[0] - 0.024)}" y="${f3(-c[1] - 0.05)}" width="0.048" height="0.1" rx="0.014"/>`
          : circleEl(c, 0.042, 'md-plate' + (far ? ' md-far-gear' : '')) + circleEl(c, 0.01, 'md-hub');
      if (g.at !== 'hands') return dumbbell(anchor(f, g.at), false);
      return front ? dumbbell(f.far.hand, false) + dumbbell(f.near.hand, false) : dumbbell(f.near.hand, false);
    }
    case 'kb': {
      const c = g.at === 'hands' ? f.near.hand : anchor(f, g.at);
      const body = add(c, [0, -0.08]);
      return `<path class="md-kb-handle" d="M${pt(add(c, [-0.03, -0.04]))} Q${pt(add(c, [0, 0.02]))} ${pt(add(c, [0.03, -0.04]))}"/>` + circleEl(body, 0.055, 'md-plate');
    }
    case 'bench': {
      const pad = `<rect class="md-pad" x="${f3(g.x)}" y="${f3(-g.h)}" width="${f3(g.w)}" height="0.045" rx="0.02"/>`;
      const legs = lineEl([g.x + 0.05, 0], [g.x + 0.05, g.h - 0.04], 'md-frame') + lineEl([g.x + g.w - 0.05, 0], [g.x + g.w - 0.05, g.h - 0.04], 'md-frame');
      let back = '';
      if (g.angle != null && g.back) {
        const end = add([g.x + 0.02, g.h], mul(up(g.angle), g.back));
        back = capsule([g.x + 0.02, g.h - 0.02], end, 0.022, 0.022, 'md-pad-solid');
      }
      return legs + back + pad;
    }
    case 'box':
      return `<rect class="md-box" x="${f3(g.x)}" y="${f3(-g.h)}" width="${f3(g.w)}" height="${f3(g.h)}" rx="0.02"/>`;
    case 'cable':
    case 'band': {
      const end = g.to ? anchor(f, g.to) : front ? anchor(f, 'hands') : f.near.hand;
      if (g.k === 'band') return lineEl(g.from, end, 'md-band') + (front ? lineEl(g.from, f.far.hand, 'md-band') : '');
      const top = Math.max(g.from[1] + 0.08, 0.2);
      // a pulley right over the body hangs from an arm off a column that stands clear of it
      const clear = Math.abs(g.from[0] - f.hip[0]) < 0.4 && g.from[1] > 0.6;
      const postX = g.from[0] + (clear ? 0.42 : 0.05);
      const arm = clear ? lineEl([g.from[0], top], [postX, top], 'md-frame') + lineEl(g.from, [g.from[0], top], 'md-frame') : '';
      return lineEl([postX, 0], [postX, top], 'md-frame') + arm + lineEl(g.from, end, 'md-cable') + circleEl(g.from, 0.024, 'md-pulley') + circleEl(end, 0.016, 'md-hub');
    }
    case 'bandBetween':
      return lineEl(f.near.hand, f.far.hand, 'md-band');
    case 'bar':
      return lineEl([g.at[0] - 0.36, g.at[1]], [g.at[0] - 0.36, 0], 'md-frame-light') + lineEl([g.at[0] - 0.36, g.at[1]], g.at, 'md-frame-light') + circleEl(g.at, 0.02, 'md-hub');
    case 'post':
      return `<rect class="md-box" x="${f3(g.x - 0.02)}" y="${f3(-g.h)}" width="0.04" height="${f3(g.h)}" rx="0.01"/>`;
    case 'pad':
      return capsule(g.a, g.b, 0.024, 0.024, 'md-pad-solid');
    case 'roller':
      return circleEl(anchor(f, g.at), 0.04, 'md-pad-solid');
    case 'handle':
      return circleEl(anchor(f, g.at), 0.022, 'md-hub');
    case 'footplate': {
      const s = f.near;
      const along = unit(sub(s.toe, s.heel));
      const out = ccw(along);
      const away = len(sub(add(s.ankle, out), s.knee)) > len(sub(sub(s.ankle, out), s.knee)) ? out : mul(out, -1);
      const a = add(add(s.heel, mul(along, -0.05)), mul(away, 0.022));
      const b = add(add(s.toe, mul(along, 0.05)), mul(away, 0.022));
      const mid = mul(add(a, b), 0.5);
      return lineEl(mid, add(mid, mul(away, 0.2)), 'md-frame') + capsule(a, b, 0.02, 0.02, 'md-pad-solid');
    }
    case 'yoke': {
      const c = add(f.neck, alongTorso(f.torso, [-0.01, 0.035]));
      const lever = lineEl(add(c, [-0.06, 0]), [g.post, c[1]], 'md-frame') + lineEl([g.post, 0], [g.post, 1.05], 'md-frame-light');
      return lever + capsule(add(c, alongTorso(f.torso, [-0.07, 0])), add(c, alongTorso(f.torso, [0.05, 0])), 0.028, 0.028, 'md-pad-solid');
    }
    case 'slider': {
      const c = anchor(f, g.at);
      return `<rect class="md-plate" x="${f3(c[0] - 0.05)}" y="-0.014" width="0.1" height="0.014" rx="0.007"/>`;
    }
  }
}

const BEHIND = new Set<Gear['k']>(['bench', 'box', 'post', 'pad', 'bar', 'footplate']);

/** What a demo is drawn with beyond the figure: the cue lines, which need the rep's other frames. */
export interface Extras {
  muscles?: Muscle[];
  effort?: number;
  cues?: Cue[];
  /** The rest and work figures, for cues that span the rep. */
  rest?: Figure;
  work?: Figure;
  traces?: Partial<Record<Ref, Vec[]>>;
}

function cueShape(c: Cue, f: Figure, gear: Gear[], ex: Extras, top: number): string {
  switch (c.k) {
    case 'plumb': {
      const x = point(ex.rest ?? f, c.at, gear)[0];
      return lineEl([x, 0], [x, top], 'md-cue');
    }
    case 'trace': {
      const path = ex.traces?.[c.at] ?? [];
      return path.length > 1 ? `<polyline class="md-cue md-trace" points="${path.map(pt).join(' ')}"/>` : '';
    }
    case 'level': {
      const y = point(c.pose === 'work' ? ex.work ?? f : c.pose === 'rest' ? ex.rest ?? f : f, c.at, gear)[1];
      return lineEl([f.hip[0] - 0.45, y], [f.hip[0] + 0.45, y], 'md-cue');
    }
    case 'line':
      return lineEl(point(f, c.from, gear), point(f, c.to, gear), 'md-cue md-cue-solid');
    case 'pin':
      return circleEl(point(f, c.at, gear), 0.04, 'md-cue md-pin');
  }
}

/** The whole frame as SVG elements (y flipped: the floor is at y = 0). */
export function drawFigure(f: Figure, gear: Gear[] = [], ex: Extras = {}): string {
  const front = f.view === 'front';
  const behind = gear.filter(g => BEHIND.has(g.k)).map(g => gearShape(g, f)).join('');
  const held = gear.filter(g => !BEHIND.has(g.k)).map(g => gearShape(g, f)).join('');
  const muscles = (ex.muscles ?? []).map(m => muscleShape(m, f, front)).join('');
  const effort = ex.effort ?? 0.6;
  const top = Math.max(f.head[1] + 0.12, 1.1);
  const cues = (ex.cues ?? []).map(c => cueShape(c, f, gear, ex, top)).join('');
  return (
    behind +
    `<g class="md-far">${sideShapes(f.far, front ? 'md-body' : 'md-far-body', front)}</g>` +
    capsule(f.neck, add(f.neck, mul(unit(sub(f.head, f.neck)), BODY.neck + BODY.headR * 0.4)), 0.03, 0.026, 'md-body') +
    torsoShape(f, 'md-body') +
    circleEl(f.head, BODY.headR, 'md-body') +
    `<g class="md-near">${sideShapes(f.near, 'md-body', front)}</g>` +
    `<g class="md-muscles" style="opacity:${f3(0.35 + 0.6 * effort)}">${muscles}</g>` +
    held +
    `<g class="md-cues">${cues}</g>`
  );
}

/** Every point drawn, for fitting the view. */
export function points(f: Figure, gear: Gear[] = []): Vec[] {
  const out: Vec[] = [f.hip, f.neck, add(f.head, [0, BODY.headR]), add(f.head, [BODY.headR, 0]), add(f.head, [-BODY.headR, 0])];
  for (const s of [f.near, f.far]) out.push(s.shoulder, s.elbow, s.hand, s.knee, s.ankle, s.heel, s.toe);
  for (const g of gear) {
    if (g.k === 'bench' || g.k === 'box') out.push([g.x, g.h], [g.x + g.w, 0]);
    if (g.k === 'bench' && g.angle != null && g.back) out.push(add([g.x, g.h], mul(up(g.angle), g.back)));
    if (g.k === 'cable' || g.k === 'band') out.push(g.from);
    if (g.k === 'bar') out.push(g.at, [g.at[0] - 0.36, g.at[1]]);
    if ((g.k === 'cable') && Math.abs(g.from[0] - f.hip[0]) < 0.4 && g.from[1] > 0.6) out.push([g.from[0] + 0.42, g.from[1] + 0.08]);
    if (g.k === 'post') out.push([g.x, g.h]);
    if (g.k === 'yoke') out.push([g.post, 1.05]);
    if (g.k === 'pad') out.push(g.a, g.b);
    if (g.k === 'plate') {
      const c = anchor(f, g.at);
      const r = f.view === 'front' ? 0.38 : 0.13;
      out.push(add(c, [r, 0.13]), add(c, [-r, -0.13]));
    }
    if (g.k === 'kb') out.push(add(anchor(f, g.at === 'hands' ? 'hands' : g.at), [0, -0.14]));
  }
  return out;
}

/** The box around a demo over a whole rep (both sides for alternating ones), as an SVG viewBox. */
export function viewBox(demo: Demo, aspect = 4 / 3): string {
  let minX = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  for (let i = 0; i <= 12; i++) {
    const base = mixPose(demo.rest, demo.work, i / 12);
    for (const p of demo.alt ? [base, swapSides(base)] : [base]) {
      for (const [x, y] of points(figure(p, demo.view ?? 'side'), demo.gear)) {
        minX = Math.min(minX, x);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
      }
    }
  }
  const pad = 0.07;
  let w = maxX - minX + 2 * pad;
  let h = maxY + 0.03 + pad;
  if (w / h < aspect) w = h * aspect;
  else h = w / aspect;
  const cx = (minX + maxX) / 2;
  return `${f3(cx - w / 2)} ${f3(-h + 0.03)} ${f3(w)} ${f3(h)}`;
}

/** The path a point takes from the rest pose to the work pose. */
export function tracePath(demo: Demo, ref: Ref): Vec[] {
  const out: Vec[] = [];
  for (let i = 0; i <= 16; i++) {
    out.push(point(figure(mixPose(demo.rest, demo.work, i / 16), demo.view ?? 'side'), ref, demo.gear));
  }
  return out;
}

/** The stylesheet for the classes above; colours follow the app's theme variables. */
export const DEMO_CSS = `
.md-svg { display: block; width: 100%; height: 100%; }
.md-floor { stroke: var(--line, #e2e2e2); stroke-width: 0.006; }
.md-body { fill: var(--md-body, #1c1c1e); }
.md-far-body { fill: var(--md-far, #c4c4c9); }
.md-foot { stroke-linejoin: round; stroke-width: 0.012; stroke: currentColor; }
.md-near .md-foot { stroke: var(--md-body, #1c1c1e); }
.md-far .md-foot { stroke: var(--md-far, #c4c4c9); }
.md-muscle { fill: var(--md-muscle, #ff6a13); transition: opacity .2s; }
.md-plate { fill: #8e8e93; stroke: #48484a; stroke-width: 0.008; }
.md-plate-big { fill: rgba(142, 142, 147, .42); stroke: #636366; stroke-width: 0.01; }
.md-far-gear { fill: #c7c7cc; stroke: #aeaeb2; }
.md-plate-ring { fill: none; stroke: #636366; stroke-width: 0.006; }
.md-hub { fill: #3a3a3c; }
.md-shaft { stroke: #3a3a3c; stroke-width: 0.014; stroke-linecap: round; }
.md-kb-handle { fill: none; stroke: #48484a; stroke-width: 0.016; stroke-linecap: round; }
.md-pad { fill: #636366; }
.md-pad-solid { fill: #636366; }
.md-box { fill: #e5e5ea; stroke: #c7c7cc; stroke-width: 0.006; }
.md-frame { stroke: #aeaeb2; stroke-width: 0.014; stroke-linecap: round; }
.md-frame-light { stroke: #d1d1d6; stroke-width: 0.012; stroke-linecap: round; }
.md-cable { stroke: #48484a; stroke-width: 0.006; }
.md-pulley { fill: #fff; stroke: #48484a; stroke-width: 0.008; }
.md-band { stroke: #30b0c7; stroke-width: 0.012; stroke-linecap: round; }
.md-cue { stroke: var(--md-cue, #276ef1); stroke-width: 0.008; stroke-dasharray: 0.025 0.02; fill: none; stroke-linecap: round; }
.md-cue-solid { stroke-dasharray: none; opacity: .85; }
.md-trace { stroke-dasharray: 0.004 0.018; stroke-width: 0.012; }
.md-pin { stroke-dasharray: none; stroke-width: 0.01; }
`;

// ------------------------------------------------------------------ balance

/** Segment masses as a share of body mass (Winter, table 4.1). */
const MASS = { head: 0.081, trunk: 0.497, upperArm: 0.028, forearm: 0.022, thigh: 0.1, shin: 0.0465, foot: 0.0145 };

/** Where the centre of mass of the body and what it holds is, as x (the only part balance cares about). */
export function centerOfMassX(f: Figure, load?: { at: Vec; mass: number }): number {
  const mid = (a: Vec, b: Vec, share = 0.5) => a[0] + (b[0] - a[0]) * share;
  let m = MASS.head * f.head[0] + MASS.trunk * mid(f.hip, f.neck, 0.5);
  let total = MASS.head + MASS.trunk;
  for (const s of [f.near, f.far]) {
    m += MASS.upperArm * mid(s.shoulder, s.elbow, 0.436) + MASS.forearm * mid(s.elbow, s.hand, 0.43);
    m += MASS.thigh * mid(s.hip, s.knee, 0.433) + MASS.shin * mid(s.knee, s.ankle, 0.433) + MASS.foot * mid(s.heel, s.toe, 0.5);
    total += 2 * (MASS.upperArm + MASS.forearm + MASS.thigh + MASS.shin + MASS.foot);
  }
  if (load) {
    m += load.mass * load.at[0];
    total += load.mass;
  }
  return m / total;
}

/** The middle of the base of support: between the heels and toes of both feet. */
export function midfoot(f: Figure): number {
  const down = [f.near, f.far].filter((s) => Math.min(s.heel[1], s.toe[1]) < 0.03);
  const xs: number[] = [];
  for (const s of down.length ? down : [f.near, f.far]) xs.push(s.heel[0], s.toe[0]);
  return (Math.min(...xs) + Math.max(...xs)) / 2;
}

/**
 * The pose with the hips moved forward or back until the body and its load balance over the
 * middle of the feet (feet stay where they are).
 */
export function balance(pose: Pose, gear: Gear[] = [], loadMass = 0, view: 'side' | 'front' = 'side'): Pose {
  const at = (dx: number): Pose => ({ ...pose, hip: [pose.hip[0] + dx, pose.hip[1]] });
  const error = (dx: number) => {
    const f = figure(at(dx), view);
    const load = loadMass ? { at: point(f, 'load', gear), mass: loadMass } : undefined;
    return centerOfMassX(f, load) - midfoot(f);
  };
  let lo = -0.3;
  let hi = 0.3;
  for (let i = 0; i < 40; i++) {
    const m = (lo + hi) / 2;
    if (error(m) > 0) hi = m;
    else lo = m;
  }
  return at((lo + hi) / 2);
}

// ------------------------------------------------------------------ one call to draw a demo

export interface Prepared {
  viewBox: string;
  floor: [number, number];
  rest: Figure;
  work: Figure;
  traces: Partial<Record<Ref, Vec[]>>;
}

/** What stays the same over the loop: the view, the end poses, the paths to trace. */
export function prepare(demo: Demo, aspect = 4 / 3): Prepared {
  const view = demo.view ?? 'side';
  const box = viewBox(demo, aspect).split(' ').map(Number);
  const traces: Partial<Record<Ref, Vec[]>> = {};
  for (const c of demo.cues ?? []) {
    if (c.k === 'trace') traces[c.at] = tracePath(demo, c.at);
  }
  return { viewBox: viewBox(demo, aspect), floor: [box[0], box[0] + box[2]], rest: figure(demo.rest, view), work: figure(demo.work, view), traces };
}

/** One frame of a demo as SVG markup (the inside of an <svg> with the prepared viewBox). */
export function render(demo: Demo, prep: Prepared, frame: Frame, muscles: Muscle[] = [], showCues = true): string {
  const f = figure(frame.pose, demo.view ?? 'side');
  const floor = `<line class="md-floor" x1="${prep.floor[0]}" y1="0" x2="${prep.floor[1]}" y2="0"/>`;
  return (
    floor +
    drawFigure(f, demo.gear, {
      muscles,
      effort: frame.effort,
      cues: showCues ? demo.cues : [],
      rest: prep.rest,
      work: prep.work,
      traces: prep.traces,
    })
  );
}
