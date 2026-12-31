/**
 * Plays a short scene from a list of steps ("walk to the mirror, turn to it, bow deeply, hold three seconds").
 * The steps are written by the director agent (ml-service/squad_stage.py); every verb here is something a body
 * or a thing can really do, and they combine freely, so a scene is staged rather than picked from a list.
 */
import { add, CharacterId, DEG, drawBody, Face, LOOKS, Look, mix, onTorso, Part, Pose, project, solve, STAND, torsoOf, V3, Wear } from './rig';
import { BELL, esc, lines, PROPS, SET, SLED } from './props';

export type Fx = 'sweat' | 'sparkle' | 'puff' | 'impact' | 'question' | 'exclaim' | 'zzz' | 'stars' | 'note' | 'breath' | 'bulb' | 'shake' | 'confetti';
export interface Step {
  who: string; do: string; to?: string; obj?: string; how?: string; hold?: number; times?: number; text?: string;
  face?: Face; fx?: Fx; together?: boolean;
}
/** ledge: something high up to hang from (under) and to stand on (top), x to the side of where they will land, for pages that have one, such as the first screen. */
export interface Scene { cast: CharacterId[]; steps: Step[]; board?: string; ledge?: { x: number; under: number; top: number } }

type Hand = V3 | string;
type Patch = Partial<Omit<Pose, 'handL' | 'handR'>> & { hl?: Hand; hr?: Hand };
type Extra = (u: number, t: number, p: Pose) => void;
interface Seg { t0: number; t1: number; from: Pose; to: Pose; ease: number; extra?: Extra }
interface Mark<T> { t0: number; t1: number; v: T }
type Grip = 'L' | 'R' | 'both' | 'worn' | 'head' | 'foot' | 'under' | 'lap';
interface PropKey { t0: number; t1: number; by?: Actor; grip?: Grip; pos?: V3; arc?: number; turns?: number; rot?: number; hidden?: boolean; bounce?: number; wobble?: number; broken?: boolean; swing?: boolean; waist?: boolean; blind?: boolean; spin?: boolean; drape?: boolean; sled?: boolean }

const PARTNERS = Object.keys(LOOKS);
/** Small enough to come out of a pocket when it is first needed. */
const POCKET = ['notebook', 'pen', 'paper', 'coin', 'key', 'phone', 'tape', 'medal', 'sunglasses', 'paper_hat', 'stopwatch', 'flower', 'ruler', 'sticky', 'egg', 'charger', 'umbrella', 'tube', 'pebble', 'calculator', 'level', 'scissors', 'ribbon_piece'];
/** How far these stick up over the hand that holds them. */
const TALL: Record<string, number> = { umbrella: 92, balloon: 84, sign: 66 };
/** Feet on the plate of the leg press: 0 knees to the chest, 1 pushed out, but not locked. */
const SOLES = (u: number): Patch => { const y = mix(60, 86, u), z = mix(22, 50, u); return { footL: [9, y, z], footR: [-9, y - 3, z], heel: -1, knees: .1 }; };
const HEAVY = ['dumbbell', 'kettlebell', 'two_dumbbells', 'dumbbell_pile'], SMALL = ['trophy', 'medal', 'water', 'cup', 'coin', 'egg', 'notebook', 'laptop', 'jar', 'metronome', 'flower', 'stopwatch', 'calculator'];
const WEIGHTS = ['barbell', 'barbell_back', 'dumbbells', 'pulley'];
/** What a pair of hands that hold something big can go on doing; for anything else it is put down first. */
const ONE_THING = ['walk', 'run', 'tiptoe', 'turn', 'step_back', 'stomp', 'jog', 'spin', 'jump', 'climb', 'step_down', 'stand', 'get_up', 'pop_up', 'sit', 'lie', 'crouch', 'kneel', 'bow', 'nod', 'shake_head', 'look', 'peek', 'ignore', 'sway', 'tremble', 'sigh', 'sleep', 'wait', 'stay', 'freeze', 'dance', 'say', 'blow', 'read', 'cheer', 'attention', 'tread', 'pace_out', 'scoot', 'slide_down', 'roll_over', 'feet_up', 'tap_foot', 'mimic', 'rest_head'];
/** What "stand" with a place means getting up on. */
const UPON = ['podium', 'box', 'scale'];
const WITH_IT = ['put_down', 'place', 'hold', 'hug', 'show', 'raise', 'give', 'throw', 'toss', 'drop', 'wear', 'put_on', 'balance', 'fall', 'trip', 'type', 'unroll', 'write', 'take', 'pick_up', 'train', 'flip', 'hide', 'shout', 'close', 'lower', 'measure', 'reach', 'drag', 'look_under'];
const clone = (p: Pose): Pose => ({ ...p, footL: [...p.footL], footR: [...p.footR], handL: [...p.handL], handR: [...p.handR] });
const clamp = (v: number, a: number, b: number) => Math.min(b, Math.max(a, v));

/** Units a second, on average over a move: about a full reach in a sixth of a second. */
const FASTEST = 420;

/** ease: 0 floats in and out, 1 snaps with a little overshoot. */
const curve = (u: number, ease: number) => {
  const soft = u * u * (3 - 2 * u);
  if (ease <= 0) return soft;
  const c = 1.1, v = mix(u, soft, .5) - 1, snap = 1 + (c + 1) * v * v * v + c * v * v;
  return mix(soft, snap, ease);
};

function blend(a: Pose, b: Pose, u: number, round = true): Pose {
  const o = {} as Record<string, unknown>;
  for (const k of Object.keys(a) as (keyof Pose)[]) {
    const p = a[k], q = b[k];
    o[k] = Array.isArray(p) ? p.map((v, i) => mix(v, (q as V3)[i], u)) : mix(p as number, q as number, u);
  }
  const out = o as unknown as Pose, far = (p: V3, q: V3) => Math.hypot(p[0] - q[0], p[1] - q[1], p[2] - q[2]);
  if (!round) return out;
  // Hands swing round in front of the body instead of passing through it, and out past the shoulder on a long way up or down
  const wide = (p: V3, q: V3) => Math.sin(Math.PI * u) * Math.min(32, Math.max(0, Math.abs(p[1] - q[1]) - 36) * .6);
  out.handL[0] += wide(a.handL, b.handL); out.handR[0] -= wide(a.handR, b.handR);
  out.handL[2] += Math.sin(Math.PI * u) * Math.min(14, far(a.handL, b.handL) * .22);
  out.handR[2] += Math.sin(Math.PI * u) * Math.min(14, far(a.handR, b.handR) * .22);
  return out;
}

/** Places a hand can be, for the left (1) or right (-1) side. */
function hand(p: Pose, h: Hand, s: 1 | -1, w: number): V3 {
  if (typeof h !== 'string') return [h[0] * s, h[1], h[2]];
  const T = (a: number, b: number, c: number) => onTorso(p, [a * s, b, c]), sh = 17 * w;
  const spots: Record<string, () => V3> = {
    side: () => { const q = T(sh + 1, 37, 0), lying = Math.abs(p.tilt) > 45; return lying ? T(sh + 8, -14, 0) : [q[0] + 6 * s, q[1] - 51, q[2] + 4]; },
    hip: () => T(18, 4, 4), chest: () => T(5, 25, 19), belly: () => T(4, 8, 18), cross: () => T(-11, 22, 16), desk: () => T(7, 15, 27), mouth: () => T(3, 55, 24), eyes: () => T(6, 69, 25),
    brow: () => T(16, 75, 15), crown: () => T(6, 103, 2), ear: () => T(26, 68, 4), nape: () => T(12, 60, -16), chin: () => T(3, 49, 21), pocket: () => T(15, -3, 7), cheek: () => T(17, 54, 15), wall: () => T(20, 52, 40), up: () => T(17, 106, 5), upout: () => T(44, 92, 4), out: () => T(66, 36, 4),
    fwd: () => T(10, 38, 52), fwdup: () => T(30, 62, 34), tell: () => T(33, 37, 30), low: () => T(12, 8, 44), behind: () => T(4, 6, -13), knee: () => [14 * s, 40, 26], floor: () => [13 * s, 8, 36], floorside: () => [40 * s, 8, 4], toes: () => [11 * s, 12, 14],
    point: () => T(2, 38, 56), high: () => T(27, 88, 28), press: () => T(16, 34, 54), rackpos: () => T(17, 38, 12),
  };
  return (spots[h] ?? spots['side'])();
}

class Actor {
  pose: Pose; t = 0; segs: Seg[] = []; faces: Mark<Face>[] = []; fx: Mark<Fx>[] = []; talk: Mark<number>[] = [];
  counted = 0; lastDid = ''; repeats = false;
  /** In the seat of the leg press: the back stays on the pad and the feet on the plate, whatever the head and hands do. */
  leant = false;
  hl: Hand = 'side'; hr: Hand = 'side'; locked = false; posture = 'stand'; mood: Face = 'calm'; holding: Partial<Record<Grip, string>> = {};
  constructor(public id: CharacterId, public home: number, public look: Look = LOOKS[id]) {
    this.pose = clone(STAND); this.pose.x = home; Object.assign(this.pose, this.rest(), this.feet()); this.resolve();
  }
  /** How this one stands when nothing is asked of it. */
  rest(stand = this.posture === 'stand'): Patch {
    if (this.leant) { const { hip, back, pitch, headPitch } = this.pose; return { hip, back, pitch, headPitch }; }
    if (!stand) { const { hip, back, pitch, headPitch } = POSTURES[this.posture](this) as Pose; return { hip, back, pitch, headPitch }; } // sitting people settle back into sitting
    const s = this.look.slump; return { pitch: s * .7, headPitch: s * .7, hip: 73 - Math.max(0, s) * .15, back: Math.max(0, s) * .3, ...(this.look.manner === 'limp' ? { side: 5, headRoll: -8, hip: 70 } : {}) };
  }
  /** Where the feet are when this one just stands. */
  feet(): Pick<Pose, 'footL' | 'footR'> { const m = this.look.manner; return m === 'drill' ? { footL: [6, 4, 0], footR: [-6, 4, 0] } : m === 'limp' ? { footL: [13, 4, 6], footR: [-9, 4, -2] } : { footL: [10, 4, 0], footR: [-10, 4, 0] }; }
  resolve(): void { this.pose.handL = hand(this.pose, this.hl, 1, this.look.wide); this.pose.handR = hand(this.pose, this.hr, -1, this.look.wide); }
  /** Moves to a changed posture in `d` seconds, at this character's own speed. */
  to(d: number, patch: Patch, o: { ease?: number; extra?: Extra; raw?: boolean } = {}): this {
    const from = clone(this.pose), { hl: wantL, hr: wantR, ...rest } = patch, hl = this.locked ? undefined : wantL, hr = this.locked ? undefined : wantR, before = d * (o.raw ? 1 : this.look.tempo);
    for (const k of Object.keys(rest) as (keyof typeof rest)[]) if (rest[k] === undefined) delete rest[k]; // not every posture has a view on everything
    if (this.leant && rest.pitch !== undefined) rest.pitch = Math.min(rest.pitch, -24);
    Object.assign(this.pose, rest);
    // Lying down, nobody bends into the floor: a sigh or a yawn only lifts them off it
    if (rest.pitch !== undefined && Math.abs(this.pose.tilt) > 45) this.pose.pitch = this.pose.tilt < 0 ? Math.max(0, rest.pitch) : Math.min(0, rest.pitch);
    if (rest.headPitch !== undefined && Math.abs(this.pose.tilt) > 45) this.pose.headPitch = this.pose.tilt < 0 ? Math.max(0, rest.headPitch) : Math.min(4, rest.headPitch);
    if (this.posture === 'flop' && rest.hip === undefined && rest.pitch !== undefined) this.pose.pitch = clamp(rest.pitch, 104, 126); // over the bench until they get up
    const seen = (h: Hand): Hand => this.leant && (h === 'upout' || h === 'up') ? [22, 118, 46] : h; // seen from the side, arms straight up would cross the face
    if (hl !== undefined) this.hl = seen(hl);
    if (hr !== undefined) this.hr = seen(hr);
    this.resolve();
    // Quick is fine, but nobody's hand or head crosses the picture between two frames
    const p = solve(from, this.look), q = solve(this.pose, this.look), ends = o.raw ? 0 : Math.max(...[[p.head, q.head], [p.armL[2], q.armL[2]], [p.armR[2], q.armR[2]]].map(([u, v]) => Math.hypot(u[0] - v[0], u[1] - v[1], u[2] - v[2])));
    const dur = Math.max(.05, before, ends / (FASTEST * (this.look.tempo < .9 ? 1.25 : 1)));
    this.segs.push({ t0: this.t, t1: this.t + dur, from, to: clone(this.pose), ease: o.ease ?? this.look.snap, extra: o.extra });
    this.t += dur;
    return this;
  }
  /** Repeats a small movement on top of the present posture for `d` seconds. */
  act(d: number, extra: Extra): this { return this.to(d, {}, { extra, raw: true }); }
  wait(d: number): this { this.t += d; return this; }
  size(v: number): number { return v * this.look.size; }
  turnTo(yaw: number, d = .35): this {
    // Someone lying down end-on to us is only a heap: they stay in profile
    if (Math.abs(this.pose.tilt) > 45) { if (Math.abs(Math.sin(yaw * DEG)) < .5) return this; yaw = Math.sin(yaw * DEG) > 0 ? 90 : -90; }
    // Leaning back in a machine only the head turns
    if (this.leant) return this.to(d, { headYaw: clamp(yaw - this.pose.yaw, -55, 55), headPitch: 14 });
    // How these two sit only shows from the side: they turn their head
    if (this.look.manner && ['sit', 'seat'].includes(this.posture) && Math.abs(Math.sin(yaw * DEG)) < .75) { const s = Math.sign(Math.sin(this.pose.yaw * DEG)) || 1, y = 52 * s; return this.to(d, { yaw: y, headYaw: clamp(yaw - y, -62, 62) }); }
    let y = yaw; while (y - this.pose.yaw > 180) y -= 360; while (y - this.pose.yaw < -180) y += 360;
    // Turning right round goes past us, not away from us
    if (Math.abs(y - this.pose.yaw) > 100 && Math.cos((y + this.pose.yaw) / 2 * DEG) < -.05 && Math.cos(y * DEG) > -.7 && Math.cos(this.pose.yaw * DEG) > -.7) y += y > this.pose.yaw ? -360 : 360;
    return Math.abs(y - this.pose.yaw) < 4 ? this : this.to(d * (.6 + Math.abs(y - this.pose.yaw) / 200), { yaw: y, headYaw: 0 }, { extra: shuffle });
  }
  sample(T: number): Pose {
    let s: Seg | undefined;
    for (const g of this.segs) { if (g.t0 <= T) s = g; else break; }
    if (!s) return clone(this.segs[0]?.from ?? this.pose);
    const u = clamp((T - s.t0) / (s.t1 - s.t0), 0, 1), p = blend(s.from, s.to, curve(u, s.ease));
    if (!s.extra || u >= 1) return p;
    // A small movement on top fades in and out, or the limb would jump back when it ends
    const q = clone(p), k = clamp(Math.min(T - s.t0, s.t1 - T) / Math.min(.08, (s.t1 - s.t0) / 4), 0, 1); s.extra(u, T - s.t0, q);
    return k < 1 ? blend(p, q, k, false) : q;
  }
}

const shuffle: Extra = (u, t, p) => { p.footL[1] += Math.max(0, Math.sin(t * 22)) * 5 * Math.sin(Math.PI * u); p.footR[1] += Math.max(0, -Math.sin(t * 22)) * 5 * Math.sin(Math.PI * u); };
const at = <T>(marks: Mark<T>[], t: number): T | undefined => { let v: T | undefined; for (const m of marks) if (t >= m.t0 && t < m.t1) v = m.v; return v; };

const POSTURES: Record<string, (a: Actor) => Patch> = {
  stand: a => ({ y: 0, tilt: 0, roll: 0, side: 0, twist: 0, headYaw: 0, headRoll: 0, knees: .15, heel: 0, ...a.rest(true), ...a.feet() }),
  crouch: () => ({ tilt: 0, roll: 0, hip: 26, back: 12, pitch: 30, side: 0, twist: 0, headPitch: -16, footL: [14, 4, 3], footR: [-14, 4, 3], knees: .55, heel: 0, hl: 'knee', hr: 'knee' }),
  sit: a => a.look.manner === 'drill'
    // on the shins, back straight, hands on the knees
    ? { y: 0, tilt: 0, roll: 0, hip: 24, back: 8, pitch: -3, side: 0, twist: 0, headPitch: 0, headRoll: 0, footL: [8, 5, -36], footR: [-8, 5, -36], knees: 0, heel: 0, hl: [13, 30, 24], hr: [13, 30, 24] }
    : a.look.manner === 'limp'
    // legs straight out where they fell, propped up on the hands
    ? { y: 0, tilt: 0, roll: 0, hip: 12, back: 6, pitch: -16, side: 6, twist: 0, headPitch: 30, headRoll: -12, footL: [20, 6, 58], footR: [-14, 6, 62], knees: .3, heel: 0, hl: [27, 6, -20], hr: [27, 6, -20] }
    : ({ y: 0, tilt: 0, roll: 0, hip: 13, back: 4, pitch: 6 + Math.max(0, a.look.slump), side: 0, twist: 0, headPitch: a.look.slump * .5, footL: [-13, 6, 25], footR: [13, 6, 30], knees: 1, heel: 0, hl: [28, 18, 22], hr: [28, 18, 22] }),
  seat: a => a.look.manner === 'drill'
    ? { tilt: 0, roll: 0, hip: 42, back: 0, pitch: -3, side: 0, twist: 0, headPitch: 0, headRoll: 0, footL: [6, 4, 32], footR: [-6, 4, 32], knees: 0, heel: 0, hl: [9, 46, 30], hr: [9, 46, 30] }
    : a.look.manner === 'limp'
    // slid down until the head is almost where the back should be
    ? { tilt: 0, roll: 0, hip: 40, back: -8, pitch: -20, side: 5, twist: 0, headPitch: 32, headRoll: -10, footL: [20, 4, 58], footR: [-15, 4, 52], knees: .3, heel: 0, hl: [30, 30, 0], hr: [30, 30, 0] }
    : ({ tilt: 0, roll: 0, hip: 42, back: 0, pitch: 4 + Math.max(0, a.look.slump), side: 0, twist: 0, headPitch: a.look.slump * .5, footL: [12, 4, 32], footR: [-12, 4, 32], knees: .25, heel: 0, hl: [14, 46, 24], hr: [14, 46, 24] }),
  kneel: () => ({ tilt: 0, roll: 0, hip: 37, back: 0, pitch: 4, side: 0, twist: 0, headPitch: 0, footL: [12, 4, 22], footR: [-11, 5, -30], knees: .1, heel: 0 }),
  lie: a => a.look.manner === 'limp' ? { y: 0, tilt: -90, roll: 0, hip: 72, back: 0, pitch: 0, side: 0, twist: 0, headPitch: 0, headYaw: 14, headRoll: 0, footL: [12, 30, 0], footR: [-16, 4, 0], knees: .1, hl: [38, 142, 0], hr: 'belly' }
    : ({ y: 0, tilt: -90, roll: 0, hip: 72, back: 0, pitch: 0, side: 0, twist: 0, headPitch: 0, headYaw: 0, footL: [10, 4, 0], footR: [-10, 4, 0], knees: .15, hl: 'side', hr: 'side' }),
  prone: () => ({ y: 0, tilt: 90, roll: 0, hip: 72, back: 0, pitch: 0, side: 0, twist: 0, headPitch: -45, headYaw: 0, footL: [10, 4, 0], footR: [-10, 4, 0], hl: [24, 104, 14], hr: [24, 104, 14] }),
  flop: a => ({ hl: a.hl, hr: a.hr }), // however they fell
  allfours: () => ({ y: 0, tilt: 0, roll: 0, hip: 38, back: 26, pitch: 84, side: 0, twist: 0, headPitch: -50, footL: [10, 5, -52], footR: [-10, 5, -52], knees: 0, hl: [17, 6, 14], hr: [17, 6, 14] }),
};

interface Thing { keys: PropKey[]; text: Mark<string>[] }
interface Inset { t0: number; t1: number; kind: string; text: string }

/** Longer than this and a scene is played faster, up to MAX_RATE: nobody waits out a gag on a phone. */
const COMFORTABLE = 8.5, MAX_RATE = 1.7;

export class Clip {
  /** Seconds, as played. */
  duration = 0;
  private length = 0;
  private rate = 1;
  readonly missing: string[] = [];
  /** When something comes down on the floor, in seconds as played: a landing, a finger, a foot that taps. */
  hits: number[] = [];
  /** When somebody leaves the ledge, in seconds as played. */
  left = 0;
  private ledge = { x: 0, under: 0, top: 0 };
  private actors: Actor[] = [];
  private things: Record<string, Thing> = {};
  private spots: Record<string, { x: number; z: number; flip: number; mover?: PropKey[] }> = {};
  private insets: Inset[] = [];
  private board: Mark<string>[] = [];
  /** When a corner of the mat is off the floor. */
  private lifted: Mark<number>[] = [];
  private clockGone = Infinity;
  private box: [number, number] = [0, 0];
  private tall = 232;
  private signs: Record<string, string> = {};
  private cutAt = Infinity;
  /** Whose feet are on the plate of the leg press, and from when to when. */
  private sled?: { by: Actor; t0: number; t1: number };

  constructor(scene: Scene) {
    this.build(scene, 1);
    // a slow character with a lot to do would go on for ever: the same scene, with less time taken over each step
    if (this.length > COMFORTABLE * MAX_RATE) this.build(scene, clamp(COMFORTABLE * MAX_RATE / this.length, .45, 1));
    this.rate = clamp(this.length / COMFORTABLE, 1, MAX_RATE); this.duration = this.length / this.rate; this.hits = this.hits.map(t => t / this.rate); this.left /= this.rate;
    this.frame();
  }

  private build(scene: Scene, pace: number): void {
    this.things = {}; this.spots = {}; this.insets = []; this.board = []; this.signs = {}; this.cutAt = Infinity; this.sled = undefined; this.lifted = []; this.clockGone = Infinity; this.missing.length = 0; this.hits = []; this.left = 0;
    const look = (c: CharacterId): Look => ({ ...LOOKS[c], tempo: LOOKS[c].tempo * pace });
    const seen = scene.steps.flatMap(s => [s.who, s.to]).filter((n): n is string => !!n && PARTNERS.includes(n));
    const cast = scene.cast.filter(c => seen.includes(c)).concat(seen.filter(c => !scene.cast.includes(c as CharacterId)).filter((c, i, l) => l.indexOf(c) === i) as CharacterId[]);
    const shown = cast.length ? cast : scene.cast.slice(0, 1);
    this.actors = shown.map((c, i) => new Actor(c, shown.length === 1 ? 0 : shown.length === 2 ? (i ? 66 : -66) : (i - 1) * 92, look(c)));
    this.ledge = scene.ledge ?? { x: 0, under: 0, top: 0 };
    if (scene.board !== undefined) { this.furnish('board'); this.board.push({ t0: 0, t1: 1e9, v: scene.board }); }
    let start = .25, end = .25;
    for (const said of scene.steps) {
      const step = said.hold ? { ...said, hold: said.hold * pace } : { ...said };
      if (!step.together) start = end;
      if (step.who === 'wall_clock' && !this.things['wall_clock']) step.who = 'clock';
      const began = start, a = this.actors.find(x => x.id === step.who);
      if (a) {
        a.t = Math.max(a.t, began);
        if (step.face) { a.mood = step.face; a.faces.push({ t0: a.t, t1: 1e9, v: step.face }); }
        const t0 = a.t;
        a.repeats = step.do === 'count' && scene.steps.filter(x => x.who === step.who && x.do === 'count').length > 1;
        try { this.perform(a, step); } catch { this.missing.push(step.do); a.wait(.5); } // one step nobody foresaw is skipped, and the message still shows
        a.lastDid = step.do;
        if (step.hold) a.wait(clamp(step.hold, 0, 4));
        if (step.fx) a.fx.push({ t0: step.fx === 'impact' || step.fx === 'stars' ? Math.max(t0, a.t - .9) : t0 + .1, t1: a.t + .7, v: step.fx });
        end = Math.max(end, a.t);
      } else {
        end = Math.max(end, this.happen(step, began));
      }
    }
    this.length = end + 1.1;
  }

  // ---------------------------------------------------------------- where things are

  private furnish(name: string, near?: Actor): { x: number; z: number; flip: number } {
    if (this.spots[name]) return this.spots[name];
    const art = SET[name], many = this.actors.length > 1, side = near && near.home > 0 ? 1 : near && near.home < 0 ? -1 : 1, taken = Object.entries(this.spots).filter(([, s]) => s.z > -30).map(([, s]) => Math.sign(s.x));
    const out = taken.includes(side) && !taken.includes(-side) && !many ? -side : side;
    let spot: { x: number; z: number; flip: number };
    if (name === 'board') spot = { x: 0, z: -52, flip: 1 };
    else if (['mat', 'carpet', 'hoop', 'scale'].includes(name)) spot = { x: near ? near.pose.x : 0, z: 4, flip: 1 };
    else if (name === 'clock') spot = { x: (many ? 0 : out * 62), z: -52, flip: 1 };
    else if (!many && ['podium', 'treadmill'].includes(name)) spot = { x: out * 64, z: 0, flip: 1 };
    else if (art.back) spot = { x: many ? out * 70 : 0, z: -34, flip: 1 };
    else if (art.reach === 0) spot = { x: many ? out * 78 : 0, z: -4, flip: out };
    else spot = { x: (many ? out * 66 : 0) + out * (art.reach + (many ? 14 : 34)), z: name === 'dumbbell_rack' ? -18 : 0, flip: out };
    return this.spots[name] = spot;
  }

  private thing(name: string, first: PropKey): Thing {
    return this.things[name] ??= { keys: [{ ...first, t0: 0, t1: 0 }], text: [] };
  }

  /** Has the actor holding a thing, taking it out of nowhere only when it has not been seen yet. */
  private have(a: Actor, name: string, grip: Grip = 'R'): void {
    if (!PROPS[name]) { this.missing.push(name); return; }
    if (!this.things[name]) { const late = a.t > .6 && POCKET.includes(name); this.thing(name, { t0: 0, t1: 0, by: a, grip, hidden: late }); if (late) this.key(name, { t0: a.t + .15, t1: a.t + .15, by: a, grip }); a.holding[grip] = name; return; }
    const last = this.last(name);
    if (last.by === a && last.grip === grip) return;
    if (last.by === a) { this.key(name, { t0: a.t, t1: a.t + .15, by: a, grip }); this.let(name); a.holding[grip] = name; return; }
    if (last.by) { this.key(name, { t0: a.t, t1: a.t + .3, by: a, grip }); this.let(name); a.holding[grip] = name; return; }
    this.fetch(a, name, grip);
  }

  /** Books and laptops are opened again before they are read or written in. */
  private open(name: string, t: number): void { if (['notebook', 'laptop'].includes(name) && this.things[name] && this.last(name).broken) this.key(name, { ...this.last(name), t0: t, t1: t, broken: false }); }
  private let(name: string): void { for (const a of this.actors) for (const g of Object.keys(a.holding) as Grip[]) if (a.holding[g] === name) delete a.holding[g]; }
  private key(name: string, k: PropKey): void { this.things[name].keys.push(k); }
  private last(name: string): PropKey { const k = this.things[name].keys; return k[k.length - 1]; }

  /** Where something or someone is at this moment. */
  private where(name: string | undefined, a?: Actor): { x: number; z: number; reach: number; yaw?: number } | null {
    if (!name) return null;
    if (name === 'user' || name === 'camera' || name === 'front') return { x: a?.pose.x ?? 0, z: 44, reach: 0, yaw: 0 };
    if (name === 'self' || name === 'face') return { x: a?.pose.x ?? 0, z: a?.pose.z ?? 0, reach: 0, yaw: 0 };
    if (name === 'away') return { x: a?.pose.x ?? 0, z: -40, reach: 0, yaw: 180 };
    if (name === 'left') return { x: (a?.pose.x ?? 0) - 70, z: 0, reach: 0, yaw: -90 };
    if (name === 'right') return { x: (a?.pose.x ?? 0) + 70, z: 0, reach: 0, yaw: 90 };
    if (name === 'center') return { x: 0, z: 10, reach: 0 };
    if (name === 'home') return { x: a?.home ?? 0, z: 0, reach: 0, yaw: 0 };
    if (name === 'floor') return { x: a?.pose.x ?? 0, z: 30, reach: 0 };
    const other = this.actors.find(x => x.id === name);
    if (other) return { x: other.pose.x, z: other.pose.z, reach: 72 };
    if (name === 'board') { const s = this.furnish(name, a), d = (a?.home ?? 0) > 0 ? 1 : -1; return { x: s.x + d * 98, z: -18, reach: 0, yaw: 128 }; }
    if (SET[name]) { const s = this.furnish(name, a); return { x: s.x, z: s.z, reach: SET[name].reach, ...(SET[name].back ? { yaw: 180 } : {}) }; }
    if (PROPS[name]) {
      if (!this.things[name]) { // weights come off the rack, small things off the bench or box beside them, the rest off the floor
        const on = Object.entries(this.spots).find(([n, s]) => Math.abs(s.x - (a?.pose.x ?? 0)) < 100 && (HEAVY.includes(name) ? n === 'dumbbell_rack' : SMALL.includes(name) && ['bench', 'box', 'stool'].includes(n)));
        this.thing(name, { t0: 0, t1: 0, pos: on ? [on[1].x, PROPS[name].foot + (on[0] === 'dumbbell_rack' ? 60 : SET[on[0]].top!), on[1].z + 3] : [clamp((a?.pose.x ?? 0) + (a && a.home > 0 ? -44 : 44), -150, 150), PROPS[name].foot, 26] });
      }
      const p = this.propAt(name, a?.t ?? 1e9).pos;
      return { x: p[0], z: p[2] - 6, reach: 24 };
    }
    this.missing.push(name);
    return null;
  }

  private facing(a: Actor, name?: string): number {
    const w = this.where(name, a);
    if (!w) return a.pose.yaw;
    if (w.yaw !== undefined) return w.yaw * (name === 'board' && a.pose.x > 0 ? -1 : 1);
    const dx = w.x - a.pose.x;
    return Math.abs(dx) < 6 ? 0 : clamp(Math.atan2(dx, Math.max(0, w.z - a.pose.z) * .6) / DEG, -90, 90);
  }

  private walk(a: Actor, x: number, z: number, how = '', d0 = 0): void {
    if (a.posture !== 'stand') this.posture(a, 'stand');
    this.descend(a, x);
    const dx = x - a.pose.x, dz = z - a.pose.z, dist = Math.hypot(dx, dz * .6);
    if (dist < 8) return;
    const run = how === 'fast', sneak = how === 'sneaky', tired = how === 'tired', heel = how === 'heel', stiff = how === 'stiff', away = how === 'back', own = !run && !sneak && !tired && !heel && !stiff;
    const drill = own && a.look.manner === 'drill', limp = (own || tired) && a.look.manner === 'limp';
    const speed = run ? 190 : sneak ? 48 : tired ? 58 : heel ? 40 : stiff ? 60 : limp ? 72 : away ? 66 : 92, d = d0 || clamp(dist / speed, .4, 2.6) * Math.sqrt(a.look.tempo);
    const yaw = (Math.abs(dx) < 10 ? (dz > 0 ? 0 : 180) : Math.sign(dx) * 90) + (away ? 180 : 0), steps = Math.max(1, Math.round(dist / (run ? 46 : sneak || heel ? 24 : limp ? 27 : 34)));
    const stride = (run ? 26 : sneak ? 15 : heel ? 12 : stiff ? 15 : limp ? 14 : drill ? 21 : 18) * (away ? -1 : 1), lift = run ? 16 : sneak ? 20 : heel ? 9 : stiff ? 5 : limp ? 1 : tired ? 3 : drill ? 27 : 8, free = { l: a.hl === 'side', r: a.hr === 'side' }, apart = heel ? 1.5 : drill ? 6 : 9;
    a.turnTo(Math.abs(yaw) > 180 ? yaw - 360 * Math.sign(yaw) : yaw, .22);
    a.to(d, { x, z, pitch: run ? 16 : sneak ? 14 : tired ? 20 : limp ? 17 : drill || stiff ? -3 : a.look.slump * .7 + 3, ...(sneak ? { hl: 'chest', hr: 'chest' } : heel ? { hl: 'out', hr: 'out', headPitch: 26 } : limp ? { headPitch: 22 } : {}), ...(stiff ? { hip: 73, back: 0, headPitch: 0 } : {}) }, {
      raw: true, ease: 0, extra: (u, _t, p) => {
        const f = u * steps * Math.PI, soft = Math.min(1, Math.sin(Math.PI * u) * 2.2);
        p.footL = [apart, 4 + Math.max(0, -Math.sin(f)) * lift * soft, Math.cos(f) * stride * soft]; p.footR = [-apart, 4 + Math.max(0, Math.sin(f)) * lift * soft, -Math.cos(f) * stride * soft];
        // a knee that comes up brings the foot up under it
        if (drill) { p.footL[2] += Math.max(0, -Math.sin(f)) * 10 * soft; p.footR[2] += Math.max(0, Math.sin(f)) * 10 * soft; }
        if (stiff) { p.side += Math.sin(f) * 9 * soft; p.hip += 2 * soft; } else p.hip -= (drill ? 1 : limp ? 6 : 2 + Math.abs(Math.cos(f)) * 3) * soft;
        if (limp) { p.side += Math.sin(f) * 6 * soft; p.headRoll += Math.sin(f) * 5 * soft; } if (run) p.y += Math.abs(Math.sin(f)) * 7 * soft; if (sneak) p.heel = 1;
        const swing = run ? 26 : drill ? 32 : limp || stiff ? 3 : 15;
        if (free.l && !sneak && !heel) p.handL[2] += -Math.cos(f) * swing * soft + (limp ? 9 * soft : 0); if (free.r && !sneak && !heel) p.handR[2] += Math.cos(f) * swing * soft + (limp ? 9 * soft : 0);
        if (drill) { p.handL[1] += Math.abs(Math.cos(f)) * 7 * soft; p.handR[1] += Math.abs(Math.cos(f)) * 7 * soft; }
        if (run) { p.handL[1] += 24 * soft; p.handR[1] += 24 * soft; }
      },
    });
    a.to(.15, { ...a.rest(), ...a.feet(), ...(sneak || heel ? { hl: 'side', hr: 'side' } : {}) }, { raw: true, ease: 0 });
    if (drill) a.to(.09, { heel: 1, hip: 76 }, { raw: true }).to(.09, { heel: 0, hip: 73 }, { raw: true }); // heels together
  }

  /** Pulls a stool or a box along behind, to wherever it is wanted. */
  private haul(a: Actor, name: string, target?: string): void {
    const spot = this.spots[name] ?? this.furnish(name, a), w = target && target !== name ? this.where(target, a) : null, half = SET[name].wide / 2;
    const end = clamp(w ? (target === 'mat' ? w.x : w.x - (Math.sign(w.x - spot.x) || 1) * (w.reach ? w.reach + half : half + 30)) : spot.x + (spot.x > 0 ? -70 : 70), -140, 140), d = Math.sign(end - spot.x) || 1, gap = half + 26;
    this.walk(a, spot.x + d * gap, 10); a.turnTo(-90 * d, .25).to(.3, { hip: 56, back: 14, pitch: 38, headPitch: 4, hl: [9, 40, 32], hr: [9, 40, 32] });
    const far = Math.abs(end - spot.x), t = clamp(far / 50, .6, 2.2), steps = Math.max(1, Math.round(far / 22)); (spot.mover ??= [{ t0: 0, t1: 0, pos: [spot.x, 0, spot.z] }]).push({ t0: a.t, t1: a.t + t, pos: [end, 0, spot.z], wobble: 1 }); spot.x = end;
    a.to(t, { x: end + d * gap }, { raw: true, ease: 0, extra: (u, _t, p) => { const f = u * steps * Math.PI; p.footL[1] += Math.max(0, Math.sin(f)) * 4; p.footR[1] += Math.max(0, -Math.sin(f)) * 4; p.footL[2] += Math.cos(f) * 10; p.footR[2] -= Math.cos(f) * 10; } });
    a.to(.35, { ...a.rest(), back: 0, hl: 'side', hr: 'side' });
  }

  /** Off the box or podium somebody stands on, before they go anywhere: nobody walks on air. */
  private descend(a: Actor, x: number): void {
    const d = Math.sign(x - a.pose.x);
    if (a.pose.y > 4 && Math.abs(x - a.pose.x) > 34) a.to(.3, { y: 0, x: a.pose.x + d * 34, hip: 58 }).to(.15, { hip: 73 });
  }

  /** Walks up to something, and turns to it. */
  private go(a: Actor, name: string | undefined, how = '', near = true): void {
    const w = this.where(name, a);
    if (!w || name === 'front') return;
    if (near && !(SET[name ?? '']?.top && a.pose.y > 4 && Math.abs(a.pose.x - w.x) < 40)) {
      const from = Math.sign(a.pose.x - w.x) || -Math.sign(w.x) || 1, x = w.reach ? w.x + from * w.reach : w.x;
      const z = name === 'user' ? 34 : SET[name ?? '']?.back ? -16 : name === 'away' ? -30 : w.reach ? clamp(w.z, -10, 26) : clamp(w.z, -10, 30);
      this.walk(a, x, z, how); if (how === 'back') return;
    }
    a.turnTo(this.facing(a, name));
  }

  private posture(a: Actor, name: string, d = .5, more: Patch = {}): void {
    if (a.posture === name && !Object.keys(more).length) return;
    if (this.sled?.by === a && name !== 'seat') this.sled.t1 = a.t;
    if (name !== 'sit' && name !== 'seat') for (const n of Object.keys(this.things)) { const k = this.last(n); if (k.by === a && k.grip === 'lap') { const p = this.ahead(a, 34); this.land(n, a.t, [p[0], PROPS[n]?.foot ?? 10, p[2]], { d: .25, rot: 0 }); delete a.holding.lap; } } // off the lap before getting up
    a.leant = false;
    if (name === 'stand' && (a.posture === 'lie' || a.posture === 'prone')) a.to(.45, { ...POSTURES['crouch'](a), tilt: 0, y: 0, hl: 'floorside', hr: 'floorside' });
    if (name === 'stand' && a.look.manner === 'limp' && ['lie', 'prone', 'sit'].includes(a.posture)) a.to(.4, { hip: 54, back: 16, pitch: 52, side: 0, headPitch: 16, headRoll: 0, footL: [14, 4, 2], footR: [-14, 4, 2], knees: .3, ...(a.holding.both ? {} : { hl: 'knee', ...(a.holding.R ? {} : { hr: 'knee' }) }) }).wait(.15); // in two goes, by way of the knees
    const patch = POSTURES[name](a);
    if ((name === 'lie' || name === 'prone') && Math.abs(Math.sin(a.pose.yaw * DEG)) < .8) { a.turnTo(a.home > 0 ? (name === 'lie' ? 90 : -90) : (name === 'lie' ? -90 : 90), .25); patch.yaw = a.pose.yaw; }
    if ((name === 'lie' || name === 'prone') && this.actors.length > 1 && !more.y && Math.abs(a.pose.x) < 96) { patch.x = Math.sign(a.home || 1) * 100; patch.z = a.home > 0 ? 6 : -14; }
    const free = (h: Hand) => ['side', 'knee'].includes(String(h)) || Array.isArray(h);
    a.to(d, { ...patch, ...(name === 'stand' ? { ...(free(a.hl) ? { hl: 'side' } : {}), ...(free(a.hr) ? { hr: 'side' } : {}) } : { ...(a.holding.L || a.holding.both ? { hl: a.hl } : {}), ...(a.holding.R || a.holding.both ? { hr: a.hr } : {}) }), ...more });
    a.posture = name;
  }

  /** Three quarters round, towards the middle of the picture. */
  private aside(a: Actor): number { const s = Math.sin(a.pose.yaw * DEG); return 52 * (Math.abs(s) > .5 ? Math.sign(s) : a.home > 0 ? -1 : 1); }

  /** Into the seat of the leg press, feet on the plate. */
  private recline(a: Actor): void {
    this.furnish('legpress', a);
    const w = this.where('legpress', a)!, f = this.spots['legpress'].flip;
    if (a.posture === 'seat' && Math.abs(a.pose.x - (w.x - 22 * f)) < 6) return;
    if (a.posture !== 'stand') this.posture(a, 'stand');
    this.walk(a, w.x - 22 * f, 0); a.turnTo(90 * f); this.posture(a, 'seat', .4, { y: -14, pitch: -28, hl: 'hip', hr: 'hip' });
    a.to(.4, { ...SOLES(1) });
    this.sled = { by: a, t0: a.t - .1, t1: Infinity }; a.leant = true;
  }

  /** Where the soles are on the plate of the leg press: it moves with the feet, and waits at the top of its rail without them. */
  private sledAt(T: number): { x: number; y: number; flip: number } {
    const s = this.spots['legpress'], rest = { x: s.x + 27 * s.flip, y: 71 }, by = this.sled;
    if (!by || T < by.t0) return { ...rest, flip: s.flip };
    const b = this.bodyAt(by.by, Math.min(T, by.t1)).body, k = Math.min(clamp((T - by.t0) / .2, 0, 1), clamp(1 - (T - by.t1) / .3, 0, 1));
    return { x: mix(rest.x, (b.legL[2][0] + b.legR[2][0]) / 2, k), y: mix(rest.y, (b.legL[2][1] + b.legR[2][1]) / 2, k), flip: s.flip };
  }

  /** On the shelf of the leg press, where it rides up and down. */
  private load(a: Actor, name: string): void {
    this.have(a, name, 'R'); this.furnish('legpress', a);
    if (a.posture !== 'stand') this.posture(a, 'stand');
    const q = this.sledAt(a.t); this.walk(a, q.x + 64 * q.flip, 8); a.turnTo(-90 * q.flip).to(.4, { hr: [4, 116, 44], pitch: 6 });
    this.let(name); this.key(name, { t0: a.t, t1: a.t + .15, sled: true });
    a.wait(.2).to(.3, { hr: 'side', pitch: a.look.slump * .7 });
  }

  private free(a: Actor): Patch { return a.posture === 'stand' ? { hl: a.holding.L || a.holding.both ? a.hl : 'side', hr: a.holding.R || a.holding.both ? a.hr : 'side' } : { hl: a.holding.L || a.holding.both ? a.hl : POSTURES[a.posture](a).hl, hr: a.holding.R || a.holding.both ? a.hr : POSTURES[a.posture](a).hr }; }

  private fetch(a: Actor, name: string, grip: Grip): void {
    const p = this.propAt(name, a.t).pos, dx = p[0] - a.pose.x, was = a.posture;
    if (Math.abs(dx) > 46 || Math.abs(p[2] - a.pose.z) > 50) this.walk(a, p[0] - Math.sign(dx || 1) * 26, clamp(p[2] - 10, -10, 26));
    if (p[1] < 40 && was === 'stand') {
      a.turnTo(Math.abs(p[0] - a.pose.x) < 8 ? 0 : Math.sign(p[0] - a.pose.x) * 70, .25);
      a.to(.4, { hip: 38, back: 14, pitch: 48, headPitch: -8, knees: .3, hl: grip === 'both' ? 'floor' : 'knee', hr: 'floor' });
    } else a.to(.3, { hr: 'fwd' });
    this.key(name, { t0: a.t, t1: a.t + .12, by: a, grip }); this.let(name); a.holding[grip] = name;
    if (was === 'stand') a.to(.4, { ...a.rest(), back: 0, knees: .15, hl: grip === 'both' ? 'desk' : a.holding.L ? 'desk' : 'side', hr: 'desk' });
  }

  /** Puts something down, throws it, lets it fall: it leaves the hand and lands. */
  private land(name: string, t: number, pos: V3, o: Partial<PropKey> & { d?: number } = {}): number {
    const d = o.d ?? .45; this.let(name);
    this.key(name, { t0: t, t1: t + d, broken: this.last(name).broken, pos: [clamp(pos[0], -185, 185), pos[1], pos[2]], ...o });
    return t + d;
  }

  private ahead(a: Actor, dist: number, up = 0): V3 { const y = a.pose.yaw * DEG; return [a.pose.x + Math.sin(y) * dist, up, a.pose.z + Math.max(8, Math.cos(y) * dist)]; }

  private write(kind: string, text: string | undefined, t0: number, d = 1.9): void { if (text && kind !== 'sign' && !this.insets.some(i => i.text === text.slice(0, 26))) this.insets.push({ t0, t1: t0 + d, kind, text: text.slice(0, 26) }); }

  // ---------------------------------------------------------------- what people do

  private perform(a: Actor, s: Step): void {
    if (s.how?.startsWith('already')) { // that is how the picture opens; after a space, the how itself: "already front"
      const t = a.t, first = !a.segs.length; this.perform(a, { ...s, how: s.how.slice(8) || undefined }); if (first) { a.segs = []; a.t = t + .35; } return;
    }
    if (s.obj === 'sign' && s.text) this.signs['sign'] = s.text;
    const how = s.how ?? '', slow = how === 'slow' ? 1.8 : how === 'fast' ? .6 : 1, big = (how === 'big' ? 1.35 : how === 'small' ? .55 : 1) * a.look.size, times = clamp(s.times ?? 0, 0, 8);
    const obj = s.obj && (PROPS[s.obj] || SET[s.obj]) ? s.obj : undefined, prop = obj && PROPS[obj] ? obj : undefined, target = s.to === 'wall_clock' && !this.things['wall_clock'] ? 'clock' : s.to ?? undefined; // until somebody takes it down it is on the wall
    if (s.obj && !obj && s.do !== 'train') this.missing.push(s.obj);
    const face = () => { if (target) a.turnTo(this.facing(a, target)); };
    const up = () => { if (a.posture !== 'stand') this.posture(a, 'stand'); };
    const shaky: Extra = (_u, t, p) => { const k = Math.sin(t * 46) * 1.5; p.hip += k * .5; p.handL[0] += k; p.handR[0] -= k; p.headRoll += k; p.pitch += k * .6; };
    const extra = how === 'shaky' ? shaky : undefined;
    const back = (d = .35) => a.to(d, a.posture === 'stand' ? { side: 0, twist: 0, headYaw: 0, headRoll: 0, ...a.rest(), back: 0, knees: .15, ...this.free(a) } : { headYaw: 0, headRoll: 0, side: 0, headPitch: 0, ...(a.look.manner === 'limp' ? { headPitch: a.pose.headPitch > 0 ? a.pose.headPitch : 14 } : {}), ...this.free(a) });

    const big2 = a.holding.both, weight = !!big2 && WEIGHTS.includes(big2);
    a.locked = !!big2 && ONE_THING.includes(s.do);
    if (big2 && !a.locked && !(WITH_IT.includes(s.do) && !weight) && !(s.do === 'train')) { this.setDown(a, big2); up(); }
    if (prop === 'wall_clock' && !this.things['wall_clock'] && s.do !== 'put_down') { // up on the toes, off its nail
      up(); this.go(a, 'clock'); a.turnTo(180, .25); a.to(.35 * slow, { hl: 'up', hr: 'up', heel: 1, hip: 75, headPitch: -24 }); this.clockGone = a.t; this.thing(prop, { t0: 0, t1: 0, hidden: true }); this.key(prop, { t0: a.t, t1: a.t, by: a, grip: 'both' }); a.holding.both = prop; a.wait(.25).to(.45, { ...a.rest(), heel: 0, hl: 'desk', hr: 'desk' }); a.turnTo(0);
      if (['take', 'pick_up'].includes(s.do)) { a.wait(.2); return; }
    }
    switch (s.do) {
      // ---- getting about
      case 'walk': case 'run': case 'tiptoe': case 'drag': {
        if (prop) this.have(a, prop, 'R');
        if (s.do === 'drag' && obj && SET[obj] && !SET[obj].back) { this.haul(a, obj, target); break; }
        if (how === 'back' && target && !SET[target]?.back && a.pose.yaw === 0 && Math.abs((this.where(target, a)?.x ?? 0) - a.pose.x) < 40) { this.walk(a, a.pose.x + (a.home > 0 ? 62 : -62), -8, how); break; } // there already: backs off from it
        this.go(a, target ?? 'center', s.do === 'run' ? 'fast' : s.do === 'tiptoe' ? 'sneaky' : how === 'stuck' ? 'stiff' : how);
        if (s.do === 'drag' && prop && [...HEAVY, 'plate', 'bag', 'foam_roller'].includes(prop)) { this.setDown(a, prop); up(); } break; // that is where it was wanted
      }
      case 'pace_out': { // heel to toe, counting
        up(); const w = this.where(target ?? 'right', a)!, d = Math.sign(w.x - a.pose.x) || 1; if (Math.abs(w.x - a.pose.x) < 70) this.walk(a, w.x - d * 96, clamp(w.z, -10, 26)); this.go(a, target ?? 'right', 'heel'); break; }
      case 'tread': { // walks and gets nowhere
        up(); if (target && target !== 'user') { this.go(a, target); if (SET[target]?.back) a.turnTo(180); a.to(.25, { hl: 'wall', hr: 'wall', pitch: 12 }); } else face(); const k0 = a.look.manner === 'drill' ? 26 : a.look.manner === 'limp' ? 5 : 15;
        a.act(clamp(s.hold ?? 2, 1.2, 4), (u, t, p) => { const f = t * (how === 'slow' ? 5 : 8), k = Math.min(1, Math.sin(Math.PI * u) * 5); p.footL = [p.footL[0], 4 + Math.max(0, -Math.sin(f)) * k0 * k, Math.max(0, -Math.sin(f)) * 16 * k]; p.footR = [p.footR[0], 4 + Math.max(0, Math.sin(f)) * k0 * k, Math.max(0, Math.sin(f)) * 16 * k]; p.hip -= 2 * k; if (a.hl === 'side') p.handL[2] += Math.sin(f) * 22 * k; if (a.hr === 'side') p.handR[2] -= Math.sin(f) * 22 * k; }); s.hold = 0; back(); break; }
      case 'crawl': { const w = this.where(target ?? 'center', a)!, d = Math.sign(w.x - a.pose.x) || 1, x = w.reach ? w.x - d * (w.reach + 14) : w.x; if (Math.abs(a.pose.tilt) > 45) this.posture(a, 'crouch', .4); a.turnTo(90 * d, .25); this.posture(a, 'allfours', .5);
        const far = Math.max(24, Math.abs(x - a.pose.x)); a.to(clamp(far / 48, .7, 2.6), { x: a.pose.x + d * far, z: clamp(w.z, -10, 24) }, { raw: true, ease: 0, extra: (u, t, p) => { const f = t * 7, k = Math.min(1, Math.sin(Math.PI * u) * 4), l = Math.sin(f) * 13 * k; p.handL[2] += l; p.handR[2] -= l; p.handL[1] += Math.max(0, Math.cos(f)) * 7 * k; p.handR[1] += Math.max(0, -Math.cos(f)) * 7 * k; p.footL[2] -= l; p.footR[2] += l; p.side += Math.sin(f) * 5 * k; } }); break; }
      case 'scoot': { // gets there without getting up
        const w = this.where(target ?? 'center', a)!, d = Math.sign(w.x - a.pose.x) || 1, far = Math.max(20, Math.abs(w.x - a.pose.x) - (w.reach ? w.reach * .8 : 0)), n = clamp(Math.round(far / 20), 2, 6); if (!['sit', 'seat'].includes(a.posture)) this.posture(a, 'sit', .55 * slow);
        a.to(.3, { yaw: 52 * d, headYaw: 0, ...(a.locked ? {} : { hl: 'floorside', hr: 'floorside' }) });
        for (let i = 0; i < n; i++) a.to(.2, { footL: [a.pose.footL[0], a.pose.footL[1], a.pose.footL[2] + 6], footR: [a.pose.footR[0], a.pose.footR[1], a.pose.footR[2] + 6], pitch: a.pose.pitch + 10 }, { raw: true, ease: 0 }).to(.24, { x: a.pose.x + d * far / n, footL: [a.pose.footL[0], a.pose.footL[1], a.pose.footL[2] - 6], footR: [a.pose.footR[0], a.pose.footR[1], a.pose.footR[2] - 6], pitch: a.pose.pitch - 10 }, { raw: true, ease: 0, extra: (u, _t, p) => { p.hip += Math.sin(Math.PI * u) * 6; } });
        a.to(.2, this.free(a)); break; }
      case 'turn': face(); if (!target) a.turnTo(a.pose.yaw + 180); break;
      case 'spin': up(); a.to(.75 * slow, { yaw: a.pose.yaw + 360 * (times || 1), hl: 'out', hr: 'out' }, { ease: 0, extra: shuffle }); back(); break;
      case 'jump': { up(); const w = target && target !== 'user' ? this.where(target, a) : null, top = SET[target ?? '']?.top ?? 0;
        if (w && top && target !== 'ladder' && !(a.pose.y > 4 && Math.abs(a.pose.x - w.x) < 40)) { // up on to it, both feet at once
          const d = Math.sign(w.x - a.pose.x) || (a.home > 0 ? -1 : 1), from = w.x - d * (SET[target!].wide / 2 + 20); this.walk(a, from, w.z + 4, 'fast'); a.turnTo(90 * d, .2);
          a.to(.26, { hip: 46, back: 12, pitch: 30, headPitch: -14, hl: 'behind', hr: 'behind' }).to(.26, { x: mix(from, w.x, .55), y: top + 24, hip: 62, back: 4, pitch: 14, headPitch: 0, footL: [10, 14, 8], footR: [-10, 14, 8], hl: 'fwdup', hr: 'fwdup' }, { ease: 0 })
            .to(.2, { x: w.x, y: top, z: w.z + 4, hip: 44, back: 12, pitch: 28, headPitch: -10, footL: [11, 4, 0], footR: [-11, 4, 0], hl: 'fwd', hr: 'fwd' }, { ease: 0 });
          a.fx.push({ t0: a.t - .05, t1: a.t + .3, v: 'puff' }); a.wait(.12).to(.35, { ...a.rest(), back: 0, hl: 'side', hr: 'side' }); a.turnTo(0); break;
        }
        if (w && a.pose.y > 4 && !top) this.descend(a, w.x); // on to another place
        const y0 = a.pose.y, gap = w && !y0 ? w.x - a.pose.x : 0, far = Math.abs(gap) > w?.reach! + 14 ? gap - Math.sign(gap) * w!.reach : 0; face(); const x0 = a.pose.x, n = times || 1;
        for (let i = 0; i < n; i++) a.to(.22, { hip: 50, back: 6, pitch: 16, hl: 'behind', hr: 'behind' }).to(.22, { x: x0 + far * (i + .5) / n, y: y0 + 34 * big, hip: 74, pitch: 0, back: 0, footL: [12, 10, -6], footR: [-12, 10, -6], hl: 'upout', hr: 'upout' }, { ease: 0 }).to(.2, { x: x0 + far * (i + 1) / n, y: y0, hip: 54, footL: [12, 4, 0], footR: [-12, 4, 0], hl: 'out', hr: 'out' }, { ease: 0 }), this.hits.push(a.t); back(.25); break; }
      case 'lift_foot': up(); a.to(.35 * slow, { footL: [11, 40 * big, 22], hl: 'out', hr: 'out', side: -4 }, { ease: 0 }).act(clamp(s.hold ?? 1, .6, 4), (_u, t, p) => { p.side += Math.sin(t * 7) * 3; p.handL[1] += Math.sin(t * 7) * 6; p.handR[1] -= Math.sin(t * 7) * 6; }); s.hold = 0; a.to(.25, { footL: [...STAND.footL], side: 0 }); back(.2); break;
      case 'climb': { // up on a box, stool, bench or scale
        const on = target ?? obj ?? 'box', set = SET[on]; if (!set) break; up();
        const w = this.where(on, a)!, top = set.top ?? 10; this.walk(a, w.x - (Math.sign(w.x - a.pose.x) || 1) * (set.wide / 2 + 16), w.z);
        a.turnTo(Math.sign(w.x - a.pose.x || 1) * 90, .2).to(.35, { footR: [-9, 4 + top, 24], pitch: 18, hip: 66 }).to(.4, { x: w.x, y: top, footR: [-10, 4, 0], pitch: 4, hip: 72 }); a.turnTo(0); break; }
      case 'step_down': a.to(.35, { y: 0, x: a.pose.x + (a.home > 0 ? -46 : 46), hip: 58 }).to(.2, { hip: 73 }); break;
      case 'step_back': { face(); const d = Math.sin(a.pose.yaw * DEG); a.to(.5 * slow, { x: a.pose.x - (Math.abs(d) > .3 ? Math.sign(d) * 26 : 0), z: a.pose.z - (Math.abs(d) > .3 ? 0 : 16) }, { ease: 0, extra: shuffle }); break; }
      case 'jog': { up(); if (target) this.go(a, target, how); const on = target && SET[target]?.top; if (on) a.turnTo((this.spots[target!].flip) * 90).to(.25, { y: on }); a.act(clamp(s.hold ?? 2, 1, 4), (u, t, p) => { const f = t * (how === 'fast' ? 15 : how === 'slow' || how === 'tired' ? 7 : 11), k = Math.min(1, Math.sin(Math.PI * u) * 5); p.footL = [9, 4 + Math.max(0, -Math.sin(f)) * 16 * k, Math.cos(f) * 22 * k]; p.footR = [-9, 4 + Math.max(0, Math.sin(f)) * 16 * k, -Math.cos(f) * 22 * k]; p.pitch += 10 * k; p.hip -= 4 * k; p.y += Math.abs(Math.sin(f)) * 5 * k; p.handL[1] += 22 * k; p.handR[1] += 22 * k; p.handL[2] -= Math.cos(f) * 20 * k; p.handR[2] += Math.cos(f) * 20 * k; }); s.hold = 0; break; }
      case 'stomp': { const w = this.where(prop ?? target, a); if (w && (prop || target !== 'user')) { this.walk(a, w.x - Math.sign(w.x - a.pose.x || 1) * 24, clamp(w.z, -8, 24)); a.turnTo(Math.sign(w.x - a.pose.x || 1) * 80); } for (let i = 0; i < (times || 1); i++) a.to(.2, { footR: [-9, 32, 20], hip: 73 }).to(.1, { footR: [-9, prop ? 4 + PROPS[prop].foot : 4, 24] }, { raw: true }); a.fx.push({ t0: a.t, t1: a.t + .4, v: 'impact' }); a.wait(.4).to(.25, { footR: [-10, 4, 0] }); break; }
      // ---- high up, where the scene has a ledge
      case 'hang': a.pose.x = this.ledge.x; a.pose.y = this.ledge.under - 172 * a.look.height; a.posture = 'stand'; a.to(.05, { hl: [21, 176, 4], hr: [21, 176, 4], pitch: 0, headPitch: 6, footL: [7, 4, -5], footR: [-7, 6, -8], heel: 1, hip: 74 }, { raw: true }); break;
      case 'perch': a.pose.x = this.ledge.x; a.pose.y = this.ledge.top; if (target) a.turnTo(target === 'right' ? 90 : -90); if (how === 'flat') { a.pose.yaw = 90; a.to(.05, { ...POSTURES['prone'](a), y: this.ledge.top - 4, headPitch: -8, hl: [20, 74, 26], hr: [20, 96, 24] }, { raw: true }); a.posture = 'prone'; } break;
      case 'swing': a.act(.62 * (times || 2), (_u, t, p) => { const k = Math.sin(t * Math.PI * 2 / .62); p.footL[0] += k * 26; p.footR[0] += k * 26; p.side -= k * 9; p.headRoll += k * 8; }); break;
      case 'slip': a.act(.75, (u, _t, p) => { p.x += 34 * u * u; }); a.pose.x += 34; break;
      case 'pull_up': { // the hands stay where they are
        const y = a.pose.y, h = 30, up = { hl: [21, 176 - h, 6] as V3, hr: [21, 176 - h, 6] as V3 }, down = { hl: [21, 176, 4] as V3, hr: [21, 176, 4] as V3 };
        a.to(.6, { y: y + h * a.look.height, ...up, headPitch: -8, footL: [7, 10, -14], footR: [-7, 12, -18] }, { raw: true, ease: 0 }).wait(.15).to(1.1, { y, ...down, headPitch: 6, footL: [7, 4, -5], footR: [-7, 6, -8] }, { raw: true, ease: 0 }); break; }
      case 'drop': { // off the ledge and down; how: dive, spin, flat, or as they are
        const y0 = a.pose.y, x0 = a.pose.x, hop = how === 'dive' ? 34 : how === 'spin' ? 12 : 0, d = how === 'dive' ? .85 : clamp(Math.sqrt(y0) / 21, .35, .75), flat = how === 'flat', k = a.look.height;
        if (how === 'dive') a.to(.22, { hip: 54, back: 8, pitch: 20, hl: 'behind', hr: 'behind' }, { raw: true });
        this.left = a.t;
        const way: Patch = how === 'dive' ? { hl: [10, 178, 12], hr: [10, 178, 12], hip: 74, back: 0, pitch: 0, headPitch: 14, footL: [6, 4, -4], footR: [-6, 4, -4], heel: 1 } : how === 'spin' ? { hl: 'upout', hr: 'upout', yaw: a.pose.yaw + 360, footL: [22, 14, -4], footR: [-22, 14, -4], headPitch: 0 } : flat ? { headPitch: -20 } : { footL: [8, 6, 0], footR: [-8, 6, 0], heel: .6 };
        a.to(d, { y: 0, x: 0, ...way }, { raw: true, ease: 0 });
        const seg = a.segs[a.segs.length - 1];
        seg.extra = (u, _t, p) => {
          p.y = y0 * (1 - u * u) + hop * 4 * u * (1 - u); p.x = mix(x0, 0, how ? u : Math.min(1, u * 1.8)); // somebody who just steps off has to get clear first
          if (how !== 'dive') return;
          // over once, about the middle of the body: head first, and round on to the feet
          const turn = clamp((u - .04) / .72, 0, 1) * 360, t = turn * DEG, f = Math.abs(Math.sin(t)), tuck = Math.sin(clamp((u - .3) / .5, 0, 1) * Math.PI);
          p.tilt = turn % 360; p.y += (62 - 62 * (1 - f) * Math.cos(t)) * k - 11 * f; p.x -= 62 * (1 - f) * Math.sin(t) * k * Math.sin(p.yaw * DEG);
          p.footL[1] += tuck * 30; p.footR[1] += tuck * 30; p.footL[2] += tuck * 16; p.footR[2] += tuck * 16; p.pitch += tuck * 30; p.handL = [mix(p.handL[0], 12, tuck), mix(p.handL[1], 52, tuck), mix(p.handL[2], 24, tuck)]; p.handR = [mix(p.handR[0], -12, tuck), mix(p.handR[1], 52, tuck), mix(p.handR[2], 24, tuck)];
        };
        a.pose.yaw = ((a.pose.yaw + 540) % 360) - 180; this.hits.push(a.t);
        if (flat) { a.act(.4, (u, _t, p) => { p.y += Math.sin(Math.PI * u) * 9; }).to(.3, { headPitch: -4 }); this.hits.push(a.t - .3); break; }
        const soft = how === 'soft', held = !how; // whoever keeps their arms crossed only bends the knees
        a.to(soft ? .3 : .1, { hip: held ? 60 : 44, back: held ? 4 : 13, pitch: held ? 6 : 30, headPitch: held ? 0 : -14, footL: [11, 4, 0], footR: [-11, 4, 0], heel: 0, ...(held ? {} : how === 'spin' ? { hl: 'out', hr: 'out' } : { hl: 'fwd', hr: 'fwd' }) }, { raw: true, ease: 0 }).wait(.12);
        a.to(.3, { ...a.rest(true), ...a.feet(), back: 0, ...(held ? {} : { hl: 'side', hr: 'side' }) }, { raw: true }); break; }
      // ---- how the body rests
      case 'stand': case 'get_up': if (s.do === 'stand' && target && UPON.includes(target) && a.pose.y < 4) { this.perform(a, { ...s, do: 'climb' }); break; } // stands on it, not beside it
        this.posture(a, 'stand', (s.do === 'get_up' ? .7 : .5) * slow); face(); break;
      case 'sit': {
        const on = [target, obj].find(n => n && SET[n]?.top);
        if (on) { const w = this.where(on, a)!; if (Math.abs(w.x - a.pose.x) > 12) this.walk(a, w.x, w.z + 8, how); const low = 40 - (SET[on].top ?? 38), f = (POSTURES['seat'](a) as Pose); a.turnTo(a.look.manner ? this.aside(a) : 0); this.posture(a, 'seat', .5 * slow, { y: -low + 4, footL: [f.footL[0], low, f.footL[2]], footR: [f.footR[0], low, f.footR[2]] }); }
        else { if (target && target !== 'floor') this.go(a, target, how); if (a.look.manner) a.turnTo(this.aside(a)); if (prop) { this.under(a, prop); } if (prop === 'ball') this.posture(a, 'seat', .5 * slow, { y: 16, footL: [12, -12, 32], footR: [-12, -12, 32] }); else this.posture(a, 'sit', .55 * slow, prop ? { y: 9 } : {}); }
        break; }
      case 'lie': if (target === 'legpress') { this.recline(a); break; } {
        const on = [target, obj].find(n => n === 'bench'); up();
        if (on) { const w = this.where(on, a)!; this.walk(a, w.x, w.z + 8); a.turnTo(90); this.posture(a, 'lie', .6 * slow, { y: 34, footL: [13, 32, -34], footR: [-13, 32, -34] }); }
        else this.posture(a, how === 'face_down' || s.how === 'front' ? 'prone' : 'lie', .7 * slow, how === 'big' ? { footL: [48, 12, 0], footR: [-48, 12, 0], hl: [74, 134, 0], hr: [74, 134, 0], headYaw: 0 } : {});
        this.hits.push(a.t); break; }
      case 'crouch': up(); if (target) this.go(a, target, how, !!this.where(target, a)?.reach); this.posture(a, 'crouch', .45 * slow, prop && PROPS[prop] ? {} : {}); break;
      case 'attention': up(); a.turnTo(target && target !== 'user' ? this.facing(a, target) : 0, .25); a.to(.18, { heel: 1, hip: 76, pitch: -4, headPitch: -4, side: 0, headRoll: 0, back: 0, footL: [5, 4, 0], footR: [-5, 4, 0], ...this.free(a) }, { raw: true }).to(.09, { heel: 0, hip: 73 }, { raw: true }); a.fx.push({ t0: a.t, t1: a.t + .3, v: 'shake' }); a.wait(clamp(s.hold ?? .9, .5, 4)); s.hold = 0; break;
      case 'curl_up': if (a.posture !== 'sit') this.posture(a, 'sit', .4); a.to(.4 * slow, { hip: 13, back: 4, pitch: 44, side: 0, headPitch: 34, headRoll: 0, footL: [8, 5, 24], footR: [-8, 5, 24], knees: 0, hl: [5, 34, 38], hr: [5, 34, 38] }).wait(clamp(s.hold ?? .9, .5, 4)); s.hold = 0; break;
      case 'flop': { // folded over it like a towel
        const on = [target, obj].find(n => n && (SET[n]?.top || n === 'ball')) ?? 'bench', top = SET[on]?.top ?? 54; if (top < 32) { this.go(a, on); a.turnTo(90); this.posture(a, 'prone', .5); break; } up(); const w = this.where(on, a)!, d = Math.sign(w.x - a.pose.x) || (a.home > 0 ? -1 : 1); this.walk(a, w.x - d * 34, clamp(w.z, -4, 8) + 6); a.turnTo(90 * d, .25);
        a.to(.3, { hip: 62, pitch: 40 }).to(.4 * slow, { x: w.x - d * 20, hip: top + 22, back: -6, pitch: 122, headPitch: 26, footL: [13, 4, -22], footR: [-13, 4, -26], heel: .6, hl: [16, Math.max(8, top - 26), 50], hr: [16, Math.max(8, top - 26), 46], side: 0, headRoll: 0 }, { ease: 0 }); a.posture = 'flop'; a.act(.5, (u, t, p) => { p.handL[2] += Math.sin(t * 9) * 5 * (1 - u); p.handR[2] += Math.sin(t * 9 + 1) * 5 * (1 - u); }); break; }
      case 'slide_down': { // down along something until sitting
        const w = target ? this.where(target, a) : null; if (w) { this.go(a, target); const d = Math.sign(a.pose.x - w.x) || 1; if (SET[target!]?.back) a.to(.3, { z: Math.min(a.pose.z, w.z + 14) }); else a.to(.25, { x: w.x + d * Math.max(26, (SET[target!]?.wide ?? 30) / 2 + 10) }); a.turnTo(SET[target!]?.back ? 0 : 52 * d); } else up();
        a.to(.3, { pitch: -8, headPitch: 6, ...this.free(a) }).to(.9 * slow, { ...POSTURES['sit'](a), pitch: -6, yaw: a.look.manner ? 52 * (Math.sign(Math.sin(a.pose.yaw * DEG)) || (a.home > 0 ? -1 : 1)) : a.pose.yaw, ...(a.locked ? { hl: a.hl, hr: a.hr } : { hl: [30, 10, 8], hr: [30, 10, 8] }) }, { ease: 0 }); a.posture = 'sit'; break; }
      case 'feet_up': { // on the floor, legs up on something
        const on = target && SET[target]?.top ? target : 'box', set = SET[on], top = set.top!, w = this.where(on, a)!; up(); const d = Math.sign(w.x - a.pose.x) || 1, x = w.x - d * (set.wide / 2 - 14) + d * 34;
        this.walk(a, w.x - d * (set.wide / 2 + 26), 14); a.turnTo(90 * d, .25); a.to(.35, { ...POSTURES['crouch'](a), hl: 'floorside', hr: 'floorside' }).to(.5 * slow, { ...POSTURES['lie'](a), x, z: 10, footL: [9, 34, top], footR: [-9, 38, top], knees: 0, hl: [34, 74, -4], hr: [34, 74, -4] }, { ease: 0 }); a.posture = 'lie'; break; }
      case 'roll_over': { // half a turn about the long axis: on the back becomes on the front
        if (a.posture !== 'lie' && a.posture !== 'prone') this.posture(a, 'lie', .6); for (let i = 0; i < (times || 1); i++) {
          const down = a.posture === 'lie', to = down ? 'prone' : 'lie'; a.to(.7 * slow, { roll: 180, headPitch: 0, headYaw: 0, footL: [10, 4, 0], footR: [-10, 4, 0], ...(a.locked ? {} : { hl: 'side', hr: 'side' }), z: a.pose.z + (down ? 8 : -8) }, { ease: 0 });
          Object.assign(a.pose, { roll: 0, tilt: down ? 90 : -90, yaw: a.pose.yaw + (a.pose.yaw > 0 ? -180 : 180) }); a.resolve(); a.posture = to; const { headPitch = 0, footL, footR, hl, hr } = POSTURES[to](a); a.to(.35, { headPitch, footL: footL!, footR: footR!, ...(a.locked ? {} : { hl, hr }) }); } break; }
      case 'mimic': { // the same shape as somebody else, one arm not quite
        const mate = this.actors.find(x => x !== a && (!target || x.id === target)); if (!mate) { this.perform(a, { ...s, do: 'attention' }); break; }
        up(); const gap = mate.posture === 'stand' ? 104 : 142, off = Math.abs(mate.pose.x - a.pose.x); if (off > gap + 26 || off < gap - 16) this.walk(a, mate.pose.x + (Math.sign(a.pose.x - mate.pose.x) || 1) * gap, a.pose.z); a.turnTo(this.facing(a, mate.id)).wait(.35); a.t = Math.max(a.t, Math.min(mate.t, a.t + 1.2));
        const q = mate.pose, legs = { hip: q.hip, back: q.back, tilt: q.tilt, y: q.y, footL: [...q.footL] as V3, footR: [...q.footR] as V3, knees: q.knees }; if (Math.abs(q.tilt) < 45) a.turnTo(q.yaw); else { a.turnTo(Math.sign(q.yaw || 1) * 90); }
        a.to(.7 * slow, { ...legs, pitch: q.pitch, side: q.side, headPitch: q.headPitch, headYaw: q.headYaw, headRoll: q.headRoll, hl: [...q.handL] as V3, hr: [q.handR[0] - 0, q.handR[1] + (q.tilt ? 0 : 16), q.handR[2] + 6].map((v, i) => i ? v : -v) as V3 }); a.posture = mate.posture; a.wait(clamp(s.hold ?? 1, .6, 3)); s.hold = 0; break; }
      case 'kneel': up(); face(); this.posture(a, 'kneel', .5 * slow); break;
      case 'lean': { up(); if (target) this.go(a, target, how); const d = Math.sign(Math.sin(a.pose.yaw * DEG)) || (a.home > 0 ? 1 : -1); a.turnTo(0).to(.45, { side: 12 * d, hip: 72, footL: [10 - 14 * d, 4, 0], footR: [-10 - 14 * d, 4, 4], ...(d > 0 ? { hl: 'out' } : { hr: 'out' }) }); break; }
      // ---- the whole body
      case 'bow': {
        const mate = this.actors.find(x => x.id === target);
        if (mate) { const gap = a.pose.x - mate.pose.x; if (Math.abs(gap) < 96) this.walk(a, mate.pose.x + (Math.sign(gap) || 1) * 104, a.pose.z); a.turnTo(this.facing(a, target)); }
        else if (target && target !== 'user') this.go(a, target, '', !!this.where(target, a)?.reach); else if (target === 'user') a.turnTo(a.home > 0 ? -38 : 38); else if (Math.abs(a.pose.yaw) < 30) a.turnTo(a.home > 0 ? -72 : 72);
        const deep = how === 'small' ? 32 : how === 'big' || how === 'deep' ? 92 : 68, free = !a.holding.R && !a.holding.both;
        for (let i = 0; i < (times || 1); i++) { a.to(.55 * slow, { pitch: deep, back: 13 * deep / 70, headPitch: 12, ...(free ? { hl: 'side', hr: 'side' } : {}) }, { ease: Math.min(.3, a.look.snap), extra }); a.wait(i + 1 < (times || 1) ? .1 : clamp(s.hold ?? .7, .3, 4)); a.to(.5 * slow, { ...a.rest(), back: 0 }, { ease: 0 }); }
        s.hold = 0; break; }
      case 'nod': face(); for (let i = 0; i < (times || 2); i++) a.to(.16 * slow, { headPitch: 24 * big }).to(.16 * slow, { headPitch: -4 }); back(.15); break;
      case 'shake_head': face(); for (let i = 0; i < (times || 2); i++) a.to(.16 * slow, { headYaw: 34 * big }).to(.18 * slow, { headYaw: -34 * big }); back(.15); break;
      case 'look': { // only the head
        const y = this.facing(a, target) - a.pose.yaw, w = target ? this.where(target, a) : null, down = target && PROPS[target] && w ? 22 : target === 'floor' ? 34 : how === 'up' ? -28 : 0;
        a.to(.25 * slow, { headYaw: clamp(((y + 540) % 360) - 180, -75, 75), headPitch: down }); a.wait(.5); break; }
      case 'peek': { const w = this.where(target, a), d = w ? Math.sign(w.x - a.pose.x) || 1 : a.home > 0 ? -1 : 1; if (a.posture === 'stand') a.to(.4 * slow, { side: d * 22 * Math.max(.8, big), headYaw: d * 42, headRoll: 0, twist: d * 14 }).wait(.7).to(.18, { side: 0, headYaw: -d * 35, twist: 0, headPitch: -10 }); else a.to(.35 * slow, { headYaw: d * 60, side: d * 10 }).wait(.6).to(.15, { headYaw: -d * 30, side: 0 }); break; }
      case 'stretch': if (a.posture !== 'stand') { // where they are
          a.to(.6 * slow, a.posture === 'lie' ? { hl: [74, 134, 0], hr: [74, 134, 0], footL: [48, 12, 0], footR: [-48, 12, 0] } : { hl: 'up', hr: 'up', pitch: -8, headPitch: -14 }, { ease: 0 }).wait(clamp(s.hold ?? .9, .5, 4)); s.hold = 0; if (a.posture !== 'lie') back(.5); break;
        } up(); a.to(.6 * slow, { hl: 'up', hr: 'up', pitch: -8, headPitch: -14, heel: 1, hip: 75 }, { ease: 0 }).to(.6, { side: 18 }, { ease: 0 }).to(.8, { side: -18 }, { ease: 0 }); back(.5); break;
      case 'tremble': a.act(clamp(s.hold ?? 1.4, .6, 4), shaky); s.hold = 0; break;
      case 'sway': a.act(1.8, (u, t, p) => { p.side += Math.sin(t * 3.5) * 12 * Math.sin(Math.PI * u); p.headRoll -= Math.sin(t * 3.5) * 8; }); break;
      case 'shrug': a.to(.22, { hl: [44, 92, 22], hr: [44, 92, 22], headRoll: 10 }).wait(.55); back(); break;
      case 'sigh': a.to(.4, { pitch: -6, headPitch: -12 }).to(.7, { pitch: 22, headPitch: 26, ...this.free(a) }, { ease: 0 }).wait(.5); break;
      case 'pant': a.to(.35, a.posture === 'stand' ? { hip: 60, back: 12, pitch: 44, headPitch: -14, hl: [13, 40, 12], hr: [13, 40, 12] } : {}).act(clamp(s.hold ?? 1.6, 1, 4), (_u, t, p) => { p.pitch -= Math.abs(Math.sin(t * 7)) * 5; }); s.hold = 0; break;
      case 'dance': up(); a.act(2.2 * slow, (u, t, p) => { const k = Math.sin(t * 7), e = Math.min(1, Math.sin(Math.PI * u) * 3); p.side += k * 14 * e; p.hip -= Math.abs(Math.cos(t * 7)) * 8 * e; p.handL = [30 + k * 8, 100 + k * 30 * e, 18]; p.handR = [-30 + k * 8, 100 - k * 30 * e, 18]; p.footL[1] += Math.max(0, k) * 10 * e; p.footR[1] += Math.max(0, -k) * 10 * e; p.headRoll -= k * 10 * e; }); break;
      case 'trip': case 'fall': case 'collapse': {
        up(); const f = Math.sin(a.pose.yaw * DEG) < -.3 ? -1 : Math.sin(a.pose.yaw * DEG) > .3 ? 1 : a.home > 0 ? -1 : 1;
        if (s.do === 'collapse') { a.to(.3, { hip: 34, back: 8, pitch: 20, headPitch: 14 }); this.posture(a, 'sit', .3); }
        else if (how === 'back') { a.turnTo(90 * f, .15).to(.14, { pitch: -18, hl: 'upout', hr: 'upout', footL: [10, 20, 20], y: 6 }).to(.28, { x: a.pose.x - 20 * f, y: 0, hip: 13, back: 0, pitch: -30, footL: [12, 22, 40], footR: [-12, 6, 40], hl: [26, 6, -26], hr: [26, 6, -26], headPitch: 20 }, { ease: 0 }); a.posture = 'sit'; a.fx.push({ t0: a.t - .05, t1: a.t + .5, v: 'impact' }); }
        else { a.turnTo(90 * f, .12).to(.2, { x: a.pose.x + 16 * f, pitch: 34, footR: [-10, 16, -30], hl: 'fwdup', hr: 'fwdup' }, { ease: 0 }).to(.26, { x: a.pose.x + 40 * f, tilt: 90, hip: 70, pitch: -6, headPitch: -20, footL: [10, 4, 0], footR: [-10, 22, -18], hl: [22, 150, 10], hr: [22, 150, 10] }, { ease: 0 }).to(.1, { y: 5 }).to(.1, { y: 0 }); a.posture = 'prone'; a.fx.push({ t0: a.t - .2, t1: a.t + .4, v: 'impact' });
          for (const g of ['L', 'R', 'both'] as Grip[]) { const n = a.holding[g]; if (n) this.land(n, a.t - .4, [a.pose.x + 78 * f, PROPS[n].foot, 18], { arc: 46, turns: 1, d: .6, bounce: 1 }); } }
        break; }
      case 'pop_up': up(); a.to(.12, { hip: 46, pitch: 18 }).to(.16, { ...a.rest(), y: 14 }).to(.12, { y: 0 }); break;
      case 'slide_kneel': { // arrives on the knees
        up(); this.go(a, target ?? 'center', 'fast', !!target && target !== 'user'); const d = Math.sign(Math.sin(a.pose.yaw * DEG)) || (a.home > 0 ? -1 : 1);
        if (target === 'user') a.turnTo(0); a.to(.16, { hip: 40, footL: [11, 5, -26], footR: [-11, 5, -30], pitch: -10, hl: 'upout', hr: 'upout' }, { ease: 0 });
        a.fx.push({ t0: a.t, t1: a.t + .7, v: 'puff' }); a.to(.5, target === 'user' ? { z: a.pose.z + 14 } : { x: a.pose.x + (Math.abs(a.pose.x) < 120 ? d * 14 : 0) }, { ease: 0 }); a.posture = 'kneel'; a.wait(.4); break; }
      // ---- arms
      case 'open_arms': if (target) face(); else a.turnTo(0); a.to(.25, { hl: 'upout', hr: 'upout', pitch: -7, headPitch: -8 }).wait(s.hold ? .1 : .8); if (s.hold) { a.wait(clamp(s.hold, 0, 3)); s.hold = 0; } back(); break;
      case 'stare': { if (target && target !== 'user' && !SET[target]?.back) this.go(a, target); else face(); a.to(.3, a.posture === 'stand' ? { pitch: 15, headPitch: -10, ...this.free(a) } : { headPitch: -6 }).wait(clamp(s.hold ?? 1.4, .6, 3)); s.hold = 0; break; }
      case 'blink': for (let i = 0; i < (times || 1); i++) { a.faces.push({ t0: a.t, t1: a.t + .3, v: 'shut' }); a.to(.12, { headPitch: 12 }, { raw: true }).wait(.16).to(.12, { headPitch: 0 }, { raw: true }).wait(.2); } break;
      case 'conduct': face(); a.to(.25, { hr: [36, 112, 22], ...(a.holding.L || a.holding.both ? {} : { hl: 'behind' }) }).act(.62 * (times || 4) * (how === 'slow' ? 1.4 : 1), (_u, t, p) => { const w = t * Math.PI * 2 / (how === 'slow' ? 1.74 : 1.24); p.handR[0] += Math.sin(w) * 15; p.handR[1] += Math.abs(Math.cos(w)) * 20 - 10; p.headPitch += Math.abs(Math.cos(w)) * 6; }); back(); break;
      case 'wave': face(); a.to(.25, { hr: [38, 116, 14] }).act(1.1, (_u, t, p) => { p.handR[0] += Math.sin(t * 13) * 11; }); back(); break;
      case 'beckon': face(); a.to(.25, { hr: 'fwdup' }).act(1, (_u, t, p) => { p.handR[1] += Math.sin(t * 12) * 9; p.handR[2] -= Math.max(0, Math.sin(t * 12)) * 10; }); back(); break;
      case 'point': if (how === 'down') { // at what they are standing on; to the right with the other hand
          const d = target === 'right' ? 1 : -1, up: V3 = [36, 34, 30], down: V3 = [38, 24, 32], arm = (h: Hand): Patch => d > 0 ? { hl: h } : { hr: h }, stands = a.posture === 'stand';
          if (!stands) a.to(.3, { hr: 'low', headPitch: 24 }); else a.turnTo(0).to(.3, { ...arm(up), pitch: 12, side: -8 * d, headPitch: 20, headYaw: 26 * d });
          for (let i = 0; i < (times || 2); i++) { a.to(.14, stands ? arm(down) : { hr: [12, 0, 44] }); this.hits.push(a.t); a.to(.16, stands ? arm(up) : { hr: 'low' }); }
          a.wait(.5).to(.2, { headYaw: 0, headPitch: -2 }).wait(.7); back(); break; }
        if (target === 'self') { a.turnTo(0).to(.25, { hr: [9, 104, 17], headPitch: 8 }).to(.12, { hr: [9, 104, 21] }).to(.12, { hr: [9, 104, 17] }).wait(.8); break; } { const w = this.where(target, a), user = !target || target === 'user', dx = w ? w.x - a.pose.x : 0; if (target === 'board') { a.turnTo(a.pose.x > 0 ? -30 : 30).to(.25, { ...(a.pose.x > 0 ? { hr: [46, 128, 4] } : { hl: [46, 128, 4] }), headYaw: a.pose.x > 0 ? -30 : 30, headPitch: -16 }); } else { if (!user) a.turnTo(clamp(Math.sign(dx) * 62, -62, 62)); else a.turnTo(0); a.to(.22, { hr: how === 'up' ? 'up' : target === 'floor' || (target && PROPS[target]) ? 'low' : 'point' }); } a.wait(.8); break; }
      case 'cross_arms': face(); a.to(.3, { hl: 'cross', hr: 'cross', pitch: a.look.slump * .7 - 2 }).wait(.5); break;
      case 'hands_on_hips': face(); a.to(.3, { hl: 'hip', hr: 'hip', pitch: -3 }).wait(.5); break;
      case 'hands_behind': face(); a.to(.35, { hl: 'behind', hr: 'behind', pitch: -2 }).wait(.5); break;
      case 'facepalm': a.to(.25, { hr: 'eyes', headPitch: 18, pitch: 12 }).wait(.9); back(); break;
      case 'cover_eyes': a.to(.25, { hl: 'eyes', hr: 'eyes', headPitch: 8 }).wait(.8); if (how === 'peek') a.to(.25, { hr: [18, 112, 22] }).wait(.5); break;
      case 'cover_mouth': a.to(.2, { hl: 'mouth', hr: 'mouth' }).wait(.7); break;
      case 'clap': face(); a.to(.2, { hl: 'chest', hr: 'chest' }).act(.3 * (times || 4), (_u, t, p) => { const k = Math.abs(Math.sin(t * 10.5)) * 11; p.handL[0] += k; p.handR[0] -= k; p.handL[2] += 8; p.handR[2] += 8; }); back(); break;
      case 'high_five': case 'fist_bump': { const other = this.actors.find(x => x.id === target); if (other) { if (Math.abs(other.pose.x - a.pose.x) > 80) this.go(a, target); a.turnTo(this.facing(a, target)); other.t = Math.max(other.t, a.t - .25); other.turnTo(this.facing(other, a.id)); a.t = other.t = Math.max(a.t, other.t); const h: Hand = s.do === 'high_five' ? 'high' : 'fwd'; other.to(.22, { hr: h }, { raw: true }); a.to(.22, { hr: h }, { raw: true }); a.fx.push({ t0: a.t - .02, t1: a.t + .35, v: 'impact' }); a.wait(.35); other.wait(.35); other.to(.3, { hr: 'side' }); } else { a.turnTo(0).to(.22, { hr: s.do === 'high_five' ? [16, 118, 34] : 'fwd' }).wait(.7); } back(); break; }
      case 'salute': up(); face(); a.to(.2, { hr: 'brow', pitch: -4, hip: 74, hl: a.holding.L ? a.hl : 'side' }).wait(.8); back(); break;
      case 'flex': up(); a.turnTo(0).to(.35, { hl: [34, 126, 4], hr: [34, 126, 4], pitch: -4 }).wait(.9); back(); break;
      case 'cheer': up(); face(); a.to(.2, { hl: 'upout', hr: 'upout', pitch: -5 }).act(.9, (_u, t, p) => { p.y += Math.abs(Math.sin(t * 9)) * 11 * big; }); back(); break;
      case 'yawn': a.faces.push({ t0: a.t, t1: a.t + 1.7, v: 'shut' }); a.talk.push({ t0: a.t + .25, t1: a.t + 1.4, v: 1.2 }); a.to(.45, { headPitch: -20, pitch: a.posture === 'stand' ? -8 : a.pose.pitch - 6, ...(a.holding.R || a.holding.both ? {} : { hr: 'mouth' }), ...(a.holding.L || a.holding.both || Math.abs(a.pose.tilt) > 45 ? {} : { hl: 'up' }) }, { ease: 0 }).wait(1).to(.5, { headPitch: 14, ...this.free(a) }, { ease: 0 }); back(); break;
      case 'arms_out': a.turnTo(a.look.manner && a.posture === 'sit' ? a.pose.yaw : 0); a.to(.4 * slow, { hl: 'out', hr: 'out', ...(a.posture === 'stand' ? { pitch: 0, side: 0 } : {}) }); for (let i = 0; i < times; i++) a.to(.3, { headYaw: i % 2 ? -58 : 58 }).wait(.3); if (times) a.to(.25, { headYaw: 0 }); a.wait(clamp(s.hold ?? .8, .3, 4)); s.hold = 0; break;
      case 'hold_knees': up(); a.to(.35 * slow, { hip: 60, back: 15, pitch: 44, side: 0, headPitch: -18, headRoll: 0, knees: .1, hl: [11, 40, 14], hr: [11, 40, 14] }).wait(clamp(s.hold ?? .9, .4, 4)); s.hold = 0; break;
      case 'tense': a.to(.3, { ...(a.posture === 'stand' ? { hip: 71, pitch: 4, side: 0 } : {}), headPitch: 6, headRoll: 0, ...(a.locked || a.holding.both ? {} : { hl: [19, a.pose.hip + 30, 20], ...(a.holding.R ? {} : { hr: [19, a.pose.hip + 30, 20] }) }) }).act(clamp(s.hold ?? 1.6, .8, 4), (_u, t, p) => { const k = Math.sin(t * 52) * .9; p.handL[0] += k; p.handR[0] += k; p.headRoll += k; p.hip += k * .4; }); s.hold = 0; break;
      case 'embrace': { if (target) face(); const y = a.pose.hip; a.to(.4 * slow, { hl: [-3, y + 22, 40], hr: [-3, y + 30, 40], headPitch: 10 }).act(clamp(s.hold ?? 1.2, .6, 4), (_u, t, p) => { p.side += Math.sin(t * 2.6) * 3; }); s.hold = 0; break; }
      case 'fist_pump': face(); a.to(.18, { hr: [15, a.pose.hip + 46, 30] }, { raw: true }).to(.12, { hr: [15, a.pose.hip + 18, 16], pitch: a.pose.pitch + 5 }, { raw: true }).wait(.35); back(.25); break;
      case 'on_lap': if (prop) { if (!['sit', 'seat', 'lie'].includes(a.posture)) { this.have(a, prop, 'both'); a.locked = true; this.posture(a, 'sit', .5); a.locked = false; } else this.have(a, prop, 'both'); this.open(prop, a.t); a.to(.3, { hl: 'desk', hr: 'desk' }); this.key(prop, { t0: a.t, t1: a.t + .25, by: a, grip: 'lap' }); this.let(prop); a.holding.lap = prop; a.to(.3, { ...this.free(a), headPitch: 20 }); } break;
      case 'raise_hand': face(); a.to(.25, { hr: 'up', ...(a.holding.L || a.holding.both ? {} : { hl: a.posture === 'stand' ? 'side' : a.hl }), pitch: a.posture === 'stand' ? -3 : a.pose.pitch, side: 0, headRoll: 0 }).wait(clamp(s.hold ?? 1, .6, 4)); s.hold = 0; back(); break;
      case 'pockets': face(); a.to(.35, { hl: 'pocket', hr: 'pocket', ...(a.posture === 'stand' ? { pitch: Math.max(6, a.look.slump * .8), headPitch: 6 } : {}) }).wait(.6); break;
      case 'pat_down': { a.turnTo(0); const y = 6; a.to(.2, { hl: [22, a.pose.hip + y, 8], hr: [22, a.pose.hip + y, 8], headPitch: 20 }); for (let i = 0; i < (times || 3); i++) a.to(.1, { hl: [30, a.pose.hip + y, 10], hr: [30, a.pose.hip + y, 10] }, { raw: true }).to(.1, { hl: [18, a.pose.hip + y - (i % 2) * 8, 8], hr: [18, a.pose.hip + y - (i % 2) * 8, 8] }, { raw: true }); a.to(.3, { hl: [32, 78, 24], hr: [32, 78, 24], headPitch: 14 }).wait(.6); back(); break; }
      case 'touch': case 'stroke': { const it = target ?? obj, w = this.where(it, a); if (w && it !== 'user') this.go(a, it); const low = !!it && (!!PROPS[it] || (SET[it]?.top ?? 99) < 60 || it === 'mat'), rack = it === 'rack'; if (low && a.posture === 'stand') this.posture(a, 'crouch', .4);
        const y = low ? (SET[it!]?.top ?? 6) + 6 : rack ? 108 : 0, at0: Hand = y ? [12, y, low ? 34 : 30] : 'wall'; a.to(.3 * slow, { hl: at0, hr: at0, ...(low ? { headPitch: 10 } : {}) });
        if (s.do === 'stroke') { const n = times || 2, wide = rack ? 34 : 24; a.act(1.05 * n * Math.min(1.4, slow), (u, _t, p) => { const k = Math.sin(u * n * Math.PI * 2) * wide; p.handL[0] += k; p.handR[0] += k; p.twist += k * .35; p.side += k * .18; }); } else { a.wait(clamp(s.hold ?? 1, .5, 4)); s.hold = 0; } if (a.posture === 'stand') back(); break; }
      case 'listen': { const it = target ?? obj; if (it && it !== 'user') this.go(a, it); const low = !!it && (!!PROPS[it] || (SET[it]?.top ?? 99) < 60 || it === 'floor' || it === 'mat'), side = Math.sign(Math.sin(a.pose.yaw * DEG)) || 1; if (low) { if (Math.abs(a.pose.yaw) < 40) a.turnTo(66 * side); this.posture(a, 'allfours', .5); }
        a.to(.4 * slow, low ? { pitch: it && SET[it]?.top ? 74 : 100, headRoll: 24 * side, headPitch: -4 } : { pitch: 12, back: 0, headRoll: 26 * side, headPitch: 0, hl: 'ear' }).wait(clamp(s.hold ?? 1.3, .8, 4)); s.hold = 0; a.to(.3, low ? { headRoll: 0, pitch: 84 } : { headRoll: 0, pitch: 4, headPitch: 0, back: 0, ...this.free(a) }); break; }
      case 'reach': { // as far as the arm goes, and it is not enough
        const it = target ?? prop, w = this.where(it, a), lying = Math.abs(a.pose.tilt) > 45; if (w && it !== 'user' && !lying) { const d = Math.sign(w.x - a.pose.x) || 1; if (a.posture === 'stand' && Math.abs(w.x - a.pose.x) > 120) this.walk(a, w.x - d * 96, a.pose.z); a.turnTo(a.look.manner && a.posture === 'sit' ? 52 * d : Math.abs(w.x - a.pose.x) < 6 ? 0 : 80 * d); } else if (!lying) face();
        const high = how === 'up' || it === 'clock'; a.to(.5 * slow, high ? { hr: 'up', heel: a.posture === 'stand' ? 1 : a.pose.heel, headPitch: -22, side: 8 } : lying ? (w && (w.x - a.pose.x) * Math.sin(a.pose.yaw * DEG) * -Math.sign(a.pose.tilt) > 0 ? { pitch: 22, headPitch: 14, hr: [6, 52, 46] } : { hr: [14, 172, 14] }) : { hr: [2, a.pose.hip + 30, 66], pitch: a.pose.pitch + 26, headPitch: -10 }).act(clamp(s.hold ?? 1.2, .8, 4), (_u, t, p) => { const k = Math.sin(t * 9) * 4; p.handR[1] += k * .5; p.handR[2] += k; }); s.hold = 0; a.to(.4, { ...a.rest(), heel: 0, headPitch: 12, ...this.free(a) }); break; }
      case 'tap_foot': if (!['stand', 'seat', 'sit'].includes(a.posture)) up(); if (how !== 'slow') for (let i = 1; i < (times || 4) * 2; i += 2) this.hits.push(a.t + i * Math.PI / 15); a.act(clamp(s.hold ?? (times ? times * .4 : 1.6), .8, 4), (_u, t, p) => { const k = Math.max(0, Math.sin(t * (how === 'slow' ? 9 : 15))); p.footR[1] += k * 9; p.footR[2] += 3; }); s.hold = 0; break;
      case 'rest_head': { const w = target && target !== 'user' ? this.where(target, a) : null; if (w) { if (a.posture === 'stand') this.go(a, target); const d = Math.sign(w.x - a.pose.x) || 1; const behind = a.posture !== 'stand' && Math.sin(a.pose.yaw * DEG) * d < -.5; if (a.posture === 'stand') a.turnTo(20 * d); a.to(.6 * slow, behind ? { headPitch: -20, pitch: a.pose.pitch - 6, headRoll: 0 } : { side: d * 12, headRoll: d * 16, headPitch: 10 }, { ease: 0 }); } else a.to(.45 * slow, { hr: 'cheek', headRoll: -20, headPitch: 12, pitch: a.pose.pitch + 8 }, { ease: 0 }); a.wait(clamp(s.hold ?? 1, .6, 4)); s.hold = 0; break; }
      case 'look_under': { const it = target ?? obj ?? 'mat'; up(); this.go(a, it); const w = this.where(it, a)!, d = Math.sign(w.x - a.pose.x) || 1; if (it === 'mat') this.walk(a, w.x - 56, 12); a.turnTo(it === 'mat' ? 62 : 72 * d); this.posture(a, 'allfours', .45 * slow, { hip: 40, pitch: 78, headPitch: -8, hr: it === 'mat' ? [2, 8, 42] : [17, 6, 14] });
        if (it === 'mat') { this.lifted.push({ t0: a.t, t1: a.t + 1.6, v: 1 }); a.to(.35, { hr: [2, 34, 44] }, { raw: true }).wait(.3).to(.35, { headRoll: 16, headPitch: 14 }).wait(.6).to(.3, { hr: 'floor', headRoll: 0 }, { raw: true }); } else a.to(.35, { pitch: 98, headPitch: 6, headRoll: 18 }).wait(1.1).to(.3, { pitch: 80, headRoll: 0 }); break; }
      case 'think': a.to(.3, { hr: 'chin', hl: 'cross', headPitch: 8, headRoll: 8 }).wait(1.1); break;
      case 'scratch_head': a.to(.25, { hr: 'nape', headRoll: 8, headPitch: 6 }).act(.9, (_u, t, p) => { p.handR[1] += Math.sin(t * 20) * 3; }); back(); break;
      case 'count': { const n = times || (a.repeats ? 1 : 3); a.to(.25, { hr: [16, 100, 34], hl: a.holding.L ? a.hl : 'belly', headPitch: 4 }); a.counted = a.lastDid === 'count' ? a.counted : 0; for (let i = 0; i < n; i++) { a.fx.push({ t0: a.t, t1: a.t + .75 * slow, v: `n${Math.min(9, ++a.counted)}` as Fx }); a.to(.18, { hr: [16, 108, 38] }, { raw: true }).to(.57 * slow, { hr: [16, 100, 34] }, { raw: true, ease: 0 }); } break; }
      case 'whisper': { const w = this.where(target, a); if (w && target !== 'user') this.go(a, target); else a.turnTo(0); a.to(.3, { pitch: 18, hr: 'mouth', headPitch: -4 }).wait(1); back(); break; }
      case 'thumbs_up': face(); a.to(.22, { hr: [16, 88, 44] }).wait(.8); back(); break;
      case 'clasp': a.to(.3, { hl: 'chest', hr: 'chest', headPitch: 10 }).wait(.8); break;
      case 'tie_laces': up(); this.posture(a, 'kneel', .4, { pitch: 40, headPitch: how === 'sneaky' ? -28 : 14, hl: [10, 12, 26], hr: [-4, 12, 26] }); a.act(clamp(s.hold ?? 1.3, .8, 4), (_u, t, p) => { p.handL[0] += Math.sin(t * 11) * 4; p.handR[0] -= Math.sin(t * 11) * 4; }); s.hold = 0; break;
      case 'knock': case 'tap': { const w = this.where(target ?? obj, a), it = target ?? obj ?? ''; if (w && w.reach && (a.posture === 'stand' || Math.abs(w.x - a.pose.x) > 50)) this.go(a, it);
        if (PROPS[it] && this.things[it] && !this.last(it).by && this.propAt(it, a.t).pos[1] < 24) { // it lies on the floor: down to it
          const was = a.posture, at = this.propAt(it, a.t).pos, dx = at[0] - a.pose.x; if (Math.abs(dx) > 40) this.walk(a, at[0] - Math.sign(dx) * 30, clamp(at[2] - 6, -8, 24)); if (was === 'stand' || a.posture === 'stand') this.posture(a, 'kneel', .45 * slow);
          a.to(.25, { pitch: 34, headPitch: 16, hr: 'floor' }); for (let i = 0; i < (times || 2); i++) a.to(.13, { hr: [-6, 24, 30] }, { raw: true }).to(.09, { hr: 'floor' }, { raw: true }); a.wait(.2); a.to(.3, { ...(POSTURES[a.posture]?.(a) ?? {}), pitch: 4, headPitch: 0 }); break;
        } a.to(.2, { hr: target && PROPS[target] ? 'low' : 'fwd' }); for (let i = 0; i < (times || 3); i++) a.to(.09, { hr: target && PROPS[target] ? 'desk' : 'high' }, { raw: true }).to(.09, { hr: target && PROPS[target] ? 'low' : 'fwd' }, { raw: true }); back(); break; }
      // ---- with things
      case 'pick_up': if (prop) { if (!this.things[prop]) this.where(prop, a);
        if (['sit', 'seat'].includes(a.posture) && !big2 && !['banner', 'laptop', 'ball', 'two_dumbbells', 'dumbbell_pile', 'wall_clock'].includes(prop) && !this.last(prop).by && Math.abs((this.where(prop, a)?.x ?? 999) - a.pose.x) < 80) { // within reach of the seat
          a.to(.4 * slow, { pitch: 48, headPitch: 6, hr: [16, 14, 40] }); this.key(prop, { t0: a.t - .1, t1: a.t + .1, by: a, grip: 'R' }); this.let(prop); a.holding.R = prop; a.to(.35 * slow, { ...POSTURES[a.posture](a), y: a.pose.y, yaw: a.pose.yaw, footL: a.pose.footL, footR: a.pose.footR, hl: a.hl, hr: 'desk' }); break;
        } up(); this.have(a, prop, ['banner', 'laptop', 'ball', 'two_dumbbells', 'dumbbell_pile', 'wall_clock'].includes(prop) ? 'both' : 'R'); a.to(.2, { hr: 'desk' }); } break;
      case 'put_down': case 'place': if (prop && target === 'legpress') { this.load(a, prop); break; } if (prop) {
        this.have(a, prop, a.holding.both === prop ? 'both' : 'R'); const w = target ? this.where(target, a) : null, set = target && SET[target]; if (w && w.reach) this.go(a, target);
        const top = set && SET[target!].top ? SET[target!].top! : 0, stand = a.posture === 'stand', beside = !!w && !!set && !w.reach && top > 20 && stand, d = beside ? Math.sign(w!.x - a.pose.x) || (a.home > 0 ? -1 : 1) : 0;
        if (beside) { this.walk(a, w!.x - d * 64, 4); a.turnTo(70 * d); } // stands beside it, or their legs hide what is on it
        const p: V3 = w && target !== 'user' && target !== 'floor' ? (PARTNERS.includes(target!) ? [w.x - Math.sign(w.x - a.pose.x) * 30, 0, w.z + 22] : [w.x - d * (target === 'podium' ? 8 : 26), 0, w.z + (top ? 2 : 8)]) : this.ahead(a, 30); if (prop === 'wall_clock' && !w?.reach && Math.abs(Math.sin(a.pose.yaw * DEG)) < .5) p[0] += a.home > 0 ? 38 : -38; // as wide as they are
        if (stand && top < 20) a.to(.45 * slow, { hip: 36, back: 14, pitch: 46, hr: 'floor', hl: 'knee', knees: .3 }); else a.to(.35 * slow, { hr: top ? 'low' : 'floor' });
        a.t = this.land(prop, a.t, [p[0], PROPS[prop].foot + top, p[2]], { d: .16, rot: 0 }); if (s.do === 'place') a.to(.18, { hr: stand ? 'floor' : 'low' }); if (stand) a.to(.4, { ...a.rest(), back: 0, knees: .15, hl: 'side', hr: 'side' }); else a.to(.25, POSTURES[a.posture]?.(a) ?? {}); break; } break;
      case 'hold': case 'hug': if (prop) { const both = s.do === 'hug' || ['banner', 'laptop', 'foam_roller', 'cushion', 'plate', 'ball', 'bag', 'two_dumbbells', 'dumbbell_pile', 'wall_clock'].includes(prop); this.have(a, prop, both ? 'both' : 'R'); a.to(.3, both ? { hl: s.do === 'hug' ? 'cross' : 'desk', hr: s.do === 'hug' ? 'cross' : 'desk' } : { hr: 'desk' }).wait(.4); } break;
      case 'show': case 'raise': if (prop) { const both = ['banner', 'laptop', 'plate', 'foam_roller', 'ball', 'sign'].includes(prop) || s.do === 'raise' && prop === 'trophy'; this.have(a, prop, both ? 'both' : 'R'); face(); if (!target) a.turnTo(0); a.to(.35 * slow, s.do === 'raise' ? { hl: both ? 'up' : a.hl, hr: 'up', pitch: -4, headPitch: -12 } : { hl: both ? 'fwd' : a.hl, hr: 'fwd' }); this.write(prop, s.text, a.t - .1); a.wait(s.text ? 1.8 : .8); } break;
      case 'give': if (prop) { this.have(a, prop, 'R'); const other = this.actors.find(x => x.id === target && x !== a); if (other) this.go(a, target); else a.turnTo(0); a.to(.35 * slow, { hr: 'fwd', hl: 'fwd', pitch: 12 }); if (other) { other.t = Math.max(other.t, a.t - .3); other.turnTo(this.facing(other, a.id)).to(.3, { hr: 'fwd' }); a.t = other.t = Math.max(a.t, other.t); this.key(prop, { t0: a.t, t1: a.t + .2, by: other, grip: 'R' }); this.let(prop); other.holding.R = prop; other.wait(.2).to(.3, { hr: 'desk' }); a.wait(.25); back(); } else a.wait(1); } break;
      case 'take': if (prop) { const from = this.actors.find(x => x.id === target && x !== a); if (from) { this.have(from, prop); this.go(a, target); a.to(.25, { hr: 'fwd' }); from.t = Math.max(from.t, a.t); this.key(prop, { t0: a.t, t1: a.t + .15, by: a, grip: 'R' }); this.let(prop); a.holding.R = prop; a.to(.25, { hr: 'desk' }); from.to(.25, { hr: 'side' }); } else this.have(a, prop); } break;
      case 'throw': case 'toss': if (prop) { this.have(a, prop, 'R'); face(); const w = this.where(target, a), up2 = !target || how === 'up'; a.to(.25, { hr: up2 ? 'low' : 'nape', twist: up2 ? 0 : -24 }).to(.14, { hr: up2 ? 'high' : 'fwdup', twist: 0 }, { raw: true });
        if (up2) { this.let(prop); const side = Math.cos(a.pose.yaw * DEG) * -30; this.key(prop, { t0: a.t, t1: a.t + .45, pos: add(this.ahead(a, 26), [side, 178, 0]), turns: 1 }); this.key(prop, { t0: a.t + .45, t1: a.t + .85, by: a, grip: 'R' }); a.holding.R = prop; a.to(.8, { hr: 'fwdup', headPitch: -24 }, { raw: true, ease: 0 }).to(.2, { hr: 'desk', headPitch: 4 }); }
        else a.t = this.land(prop, a.t, w ? [w.x, PROPS[prop].foot, w.z + 12] : this.ahead(a, 90, PROPS[prop].foot), { arc: 50, turns: 1, d: .6, bounce: 1 }); back(.25); } break;
      case 'drop': if (prop) { this.have(a, prop, a.holding.both === prop ? 'both' : 'R'); const p = this.ahead(a, 24, PROPS[prop].foot); if (Math.abs(Math.sin(a.pose.yaw * DEG)) < .5) p[0] += a.home > 0 ? 36 : -36; /* beside the feet, not on them */ this.land(prop, a.t, p, { d: .32, bounce: 1, rot: prop === 'balloon' ? 0 : 70 }); a.to(.3, { hl: [30, 84, 24], hr: [30, 84, 24], headPitch: 22 }); a.wait(.3); back(); } break;
      case 'push': case 'pull': case 'slide': case 'nudge': {
        const was = a.posture, what = prop ?? obj ?? (target && (PROPS[target] || SET[target]) ? target : undefined); if (!what) { a.to(.3, { hl: 'fwd', hr: 'fwd', pitch: 16 }).wait(.5); back(); break; }
        const w = this.where(what, a)!, to = target && target !== what ? this.where(target, a) : null, dir = to && target !== 'user' ? Math.sign(to.x - w.x) || 1 : target === 'user' ? 0 : a.home > 0 ? -1 : 1, dist = s.do === 'nudge' || how === 'small' ? 12 : 44, low = !!PROPS[what];
        if (PROPS[what] && this.last(what).by === a) this.land(what, a.t, this.ahead(a, 28, PROPS[what].foot), { d: .2 });
        const q = this.where(what, a)!; if (low) { if (a.posture === 'stand') { this.walk(a, q.x - (dir || (a.pose.x > q.x ? -1 : 1)) * 30, clamp(q.z, -8, 24), how); a.turnTo((dir || Math.sign(q.x - a.pose.x)) * 80); this.posture(a, 'crouch', .35); } else a.turnTo(Math.sign(q.x - a.pose.x) * 60); }
        else { this.go(a, what); }
        const pull = s.do === 'pull'; a.to(.25, low ? { hr: [10, 16, 32], hl: 'knee' } : { hl: 'fwd', hr: 'fwd', pitch: pull ? -16 : 24 });
        const d = (dist > 20 ? .7 : .45) * slow * Math.sqrt(a.look.tempo);
        if (low) { const p = this.propAt(what, a.t).pos; this.key(what, { t0: a.t, t1: a.t + d, pos: [p[0] + dir * dist, p[1], p[2] + (dir ? 0 : dist * .5)], rot: 0 }); a.to(d, { x: a.pose.x + dir * dist * (dist > 20 ? .6 : 0), hr: [10, 16, dist > 20 ? 38 : 44] }, { raw: true, ease: 0, extra: extra ?? (dist > 20 ? shuffle : undefined) }); }
        else { const spot = this.spots[what], m = (pull ? -1 : 1) * Math.sign(q.x - a.pose.x || 1) * Math.min(dist, 26); (spot.mover ??= [{ t0: 0, t1: 0, pos: [spot.x, 0, spot.z] }]).push({ t0: a.t, t1: a.t + d, pos: [spot.x + m, 0, spot.z] }); spot.x += m; a.to(d, { x: a.pose.x + m }, { raw: true, ease: 0, extra: shuffle }); }
        a.wait(.2); if (!low) back(); else if (was === 'stand') this.posture(a, 'stand', .4); break; }
      case 'kick': { const w = this.where(prop ?? target, a); if (w && prop) this.walk(a, w.x - Math.sign(w.x - a.pose.x || 1) * 28, clamp(w.z, -8, 24)); const f = w ? Math.sign(w.x - a.pose.x) || 1 : 1; a.turnTo(85 * f).to(.2, { footR: [-9, 14, -26], pitch: 8 }).to(.13, { footR: [-9, 20, 38], pitch: -10 }, { raw: true }); if (prop) this.land(prop, a.t - .04, [a.pose.x + f * 110, PROPS[prop].foot, (w?.z ?? 0) + 6], { arc: PROPS[prop].round ? 4 : 26, turns: f * 1.5, d: .7 }); a.to(.25, { footR: [-10, 4, 0], pitch: a.look.slump * .7 }); break; }
      case 'wear': case 'put_on': if (prop) { const worn = PROPS[prop].worn, blind = prop === 'towel' && ['face', 'eyes', 'self_eyes'].includes(target ?? ''); this.have(a, prop, 'R'); a.to(.35, { hr: blind ? 'eyes' : worn === 'medal' || worn === 'cape' ? 'nape' : 'crown', hl: blind ? 'eyes' : worn === 'medal' || worn === 'cape' ? 'nape' : 'crown' }); const g: Grip = worn ? 'worn' : 'head'; this.key(prop, { t0: a.t, t1: a.t + .1, by: a, grip: g, blind }); this.let(prop); a.holding[g] = prop; back(); if (g === 'worn') a.wait(.3); } break;
      case 'balance': if (prop) { this.have(a, prop, 'R'); a.to(.4, { hr: 'crown', hl: 'crown' }); this.key(prop, { t0: a.t, t1: a.t + .1, by: a, grip: 'head', wobble: 1 }); this.let(prop); a.holding.head = prop; a.to(.4, { hl: 'out', hr: 'out', pitch: 0, headPitch: 0 }).act(clamp(s.hold ?? 1.2, .6, 4), (_u, t, p) => { p.side += Math.sin(t * 4) * 5; p.handL[1] += Math.sin(t * 4) * 10; p.handR[1] -= Math.sin(t * 4) * 10; }); back(); s.hold = 0; } break;
      case 'take_off': if (prop) { a.to(.3, { hr: PROPS[prop].worn === 'medal' || PROPS[prop].worn === 'cape' ? 'nape' : 'crown' }); if (this.things[prop]) { this.key(prop, { t0: a.t, t1: a.t + .1, by: a, grip: 'R' }); this.let(prop); a.holding.R = prop; } else this.have(a, prop); a.to(.3, { hr: 'desk' }); } break;
      case 'write': case 'draw': case 'erase': {
        const on = target === 'board' || obj === 'board' ? 'board' : prop === 'paper' || prop === 'banner' ? prop : prop === 'laptop' ? 'laptop' : 'notebook';
        if (on === 'board') { this.go(a, 'board', how); const d = clamp((s.text?.length ?? 6) * .13, .9, 1.8) * slow; a.to(.25, { hr: [18, 124, 40] }).act(d, (u, t, p) => { p.handR[0] += -20 + u * 40; p.handR[1] += Math.sin(t * 15) * 6; }); if (s.do === 'erase') this.board.push({ t0: a.t - d * .4, t1: 1e9, v: '' }); if (s.text) { this.board.push({ t0: a.t - d * .5, t1: 1e9, v: s.text }); this.write('board', s.text, a.t - .2); } a.turnTo(a.home > 0 ? -30 : 30); back(.25); }
        else if (on === 'laptop') this.type(a, s, slow);
        else { this.have(a, on, 'L'); this.open(on, a.t); if (!a.holding.R) this.have(a, 'pen', 'R'); a.to(.3, { hl: 'desk', hr: [5, 0, 0], headPitch: 24 }); const y = a.pose.handL[1] + 4; a.to(.1, { hr: [-1, y + 3, a.pose.handL[2] + 4] }, { raw: true }).act(clamp((s.text?.length ?? 6) * .12, .9, 1.9) * slow, (u, t, p) => { p.handR[0] += Math.sin(t * 17) * 3 - 4 + ((u * 3) % 1) * 9; p.handR[1] += Math.sin(t * 23) * 2; if (extra) extra(u, t, p); }); this.write(on, s.text, a.t - .15); if (s.text) a.wait(1.7); }
        break; }
      case 'read': case 'flip': { const n = prop ?? 'notebook'; this.have(a, n, n === 'laptop' ? 'both' : 'L'); this.open(n, a.t); a.to(.3, { hl: 'desk', hr: s.do === 'flip' ? 'desk' : a.hr, headPitch: 24 }); if (s.do === 'flip') for (let i = 0; i < (times || 2); i++) a.to(.13, { hr: [-8, 74, 32] }, { raw: true }).to(.16, { hr: 'desk' }, { raw: true }); this.write(n, s.text, a.t); a.wait(s.text ? 1.8 : 1); break; }
      case 'close': { const n = prop ?? 'notebook'; this.have(a, n, n === 'laptop' ? 'both' : 'L'); a.to(.3, { hl: 'desk', hr: 'desk', headPitch: 16 }); { const [, y, z] = a.pose.handL; a.to(.2, { hl: [16, y, z], hr: [20, y + 2, z] }).to(.14, { hl: [5, y, z], hr: [5, y, z] }, { raw: true }); } this.key(n, { ...this.last(n), t0: a.t, t1: a.t, broken: true }); a.wait(.45); back(.3); break; }
      case 'lower': { // the way down is the whole exercise
        const n = prop ?? 'dumbbell', low = PROPS[n].foot + 4, d = Math.min(1.25, slow) * Math.sqrt(a.look.tempo); up(); this.have(a, n, 'both'); a.turnTo(a.home > 0 ? -40 : 40).to(.5, { hl: [6, 96, 30], hr: [6, 96, 30], headPitch: 14 }).wait(.3);
        if (how === 'stuck') { a.to(1.3 * d, { hip: 58, back: 9, pitch: 24, hl: [6, 60, 34], hr: [6, 60, 34], headPitch: 20 }, { ease: 0, raw: true }).wait(.6); a.to(.6, { hip: 73, back: 0, pitch: a.look.slump * .7, hl: [6, 92, 30], hr: [6, 92, 30], headPitch: 4 }, { ease: 0 }); }
        else { a.to(1.9 * d, { hip: 36, back: 18, pitch: 50, knees: .35, hl: [6, low + 4, 36], hr: [6, low + 4, 36], headPitch: 0 }, { ease: 0, raw: true, extra }); const q = this.ahead(a, 34, PROPS[n].foot); this.land(n, a.t, q, { d: .12, rot: 0 }); a.wait(.4).to(.6, { ...a.rest(), back: 0, knees: .15, hl: 'side', hr: 'side' }); }
        break; }
      case 'measure': { const n = prop && prop !== target ? prop : 'ruler', w = this.where(target, a); if (w && target) this.go(a, target); this.have(a, n, 'both'); const flat = !!target && (!!PROPS[target] || (SET[target]?.top ?? 99) < 60);
        if (flat && a.posture === 'stand') a.to(.4, { hip: 48, back: 14, pitch: 40, headPitch: 6 }); const y = flat ? Math.max(20, (SET[target!]?.top ?? 16) + 14) : 110;
        a.to(.3, { hl: [15, y, 36], hr: [15, y, 36] }).act(1.5 * slow, (u, _t, p) => { const k = Math.sin(Math.PI * 2 * u) * 16; p.handL[0] += k; p.handR[0] += k; p.headYaw += k; }); if (s.text) this.write('paper', s.text, a.t - .2); this.have(a, n, 'R'); if (a.posture === 'stand') a.to(.35, { ...a.rest(), back: 0, hl: 'side', hr: 'desk' }); break; }
      case 'peel': if (prop) { const w = target && SET[target] ? target : 'board', q = this.where(w, a)!; if (!this.things[prop]) this.thing(prop, { t0: 0, t1: 0, pos: [w === 'board' ? q.x * .5 : q.x, SET[w].top ? SET[w].top! + 10 : w === 'board' ? 122 : 100, w === 'board' ? -49 : q.z + 3], rot: 6 }); this.go(a, w); const flat = !!SET[w].top; a.to(.25, { hr: flat ? 'low' : 'high' }).act(.6, (_u, t, p) => { p.handR[1] += Math.sin(t * 26) * 2.5; p.pitch -= 3; }); this.key(prop, { t0: a.t, t1: a.t + .1, by: a, grip: 'R' }); this.let(prop); a.holding.R = prop; a.to(.16, { hr: [24, 100, 26], pitch: -8 }, { raw: true }).wait(.3); a.turnTo(0); a.to(.3, { ...a.rest(), hr: 'desk' }); } break;
      case 'put_in': if (prop && target) { // dropped in from above, one at a time
        this.have(a, prop, 'R'); const mine = PROPS[target] && this.things[target] && this.last(target).by === a; if (!mine) this.go(a, target); const q = mine ? this.propAt(target, a.t).pos : PROPS[target] ? this.propAt(target, a.t).pos : [this.where(target, a)!.x, 70, 4] as V3, low = q[1] < 40;
        if (low && a.posture === 'stand') a.to(.45 * slow, { hip: 46, back: 14, pitch: 42 }); a.to(.45 * slow, { hr: mine ? [2, a.pose.handL[1] + 38, a.pose.handL[2]] : low ? [6, 56, 38] : 'high', headPitch: 20 }).wait(.35);
        this.land(prop, a.t, [q[0], q[1] - 2, q[2] + 1], { d: .22 }); this.key(prop, { ...this.last(prop), t0: a.t + .22, t1: a.t + .22, hidden: true }); this.key(target in this.things ? target : prop, { ...this.last(target in this.things ? target : prop), t0: a.t + .23, t1: a.t + .6, ...(target in this.things ? { wobble: 2 } : {}) }); a.wait(.7);
        if (target in this.things) this.key(target, { ...this.last(target), t0: a.t, t1: a.t, wobble: 0 }); if (a.posture === 'stand') a.to(.4, { ...a.rest(), back: 0, hr: 'side' }); } break;
      case 'cut': { this.have(a, prop ?? 'scissors', 'R'); if (target && SET[target]) { this.go(a, target, '', false); a.to(.3, { hr: [6, 74, 40], pitch: 14, headPitch: 10 }); } else a.to(.3, { hr: 'desk' }); a.act(.7, (_u, t, p) => { p.handR[1] += Math.abs(Math.sin(t * 13)) * 6; }); if (target === 'ribbon' || !target) { this.furnish('ribbon', a); this.cutAt = Math.min(this.cutAt, a.t); } a.wait(.3); back(); break; }
      case 'type': this.type(a, s, slow); break;
      case 'tap_keys': { const n = prop ?? 'calculator'; this.have(a, n, 'L'); a.to(.3, { hl: 'desk', hr: 'desk', headPitch: 24 }).to(.1, { hr: [-3, a.pose.handL[1] + 9, a.pose.handL[2] + 5] }, { raw: true }).act(clamp((times || 5) * .22, .7, 1.8), (_u, t, p) => { p.handR[1] += Math.abs(Math.sin(t * 14)) * 7; }); if (s.text) { this.write('sticky', s.text, a.t); a.wait(1.7); } break; }
      case 'drink': { this.have(a, prop ?? 'water', 'R'); a.to(.4 * slow, { hr: 'mouth', headPitch: -24, pitch: -4 }); if (this.last(prop ?? 'water').grip) this.last(prop ?? 'water').swing = true; const k = prop ?? 'water'; this.key(k, { t0: a.t, t1: a.t + .1, by: a, grip: 'R', rot: 115 * (Math.sin(a.pose.yaw * DEG) < 0 ? 1 : -1) }); a.wait(clamp(s.hold ?? 1, .5, 4)); s.hold = 0; this.key(k, { t0: a.t, t1: a.t + .2, by: a, grip: 'R', rot: 0 }); a.to(.3, { hr: 'desk', headPitch: 4, pitch: a.look.slump * .7 }); break; }
      case 'wipe': { if (prop) this.have(a, prop, 'R'); else if (target !== 'face') this.have(a, 'towel', 'R'); if (!target || target === 'face') a.to(.25, { hr: 'brow' }).act(.8, (_u, t, p) => { p.handR[0] += Math.sin(t * 9) * 8; }); else { this.go(a, target); a.to(.2, { hr: PROPS[target] ? 'low' : 'high' }).act(1.2, (_u, t, p) => { p.handR[0] += Math.sin(t * 9) * 14; p.handR[1] += Math.cos(t * 9) * 7; }); if (target === 'board') this.board.push({ t0: a.t - .5, t1: 1e9, v: '' }); } back(); break; }
      case 'stick': { const n = prop ?? 'paper', w = target ?? 'board'; this.have(a, n, 'R'); this.go(a, w); a.to(.25, { hr: 'high' }); if (SET[w]) { const q = this.where(w, a)!; this.land(n, a.t, [w === 'board' ? q.x * .5 : q.x, w === 'board' ? 122 : 100, w === 'board' ? -49 : q.z + 3], { d: .1, rot: 6 }); for (let i = 0; i < 2; i++) a.to(.1, { hr: 'fwd' }, { raw: true }).to(.1, { hr: 'high' }, { raw: true }); } if (s.text) this.write(n, s.text, a.t); a.turnTo(0); back(); break; }
      case 'straighten': case 'press_down': {
        if (s.do === 'straighten' && prop && (SET[target ?? '']?.top ?? 0) > 20) { this.perform(a, { ...s, do: 'place' }); break; } // its right place is up there
        const sheet = ['paper', 'sticky'].find(x => x === prop || (!prop || prop === target) && Object.values(a.holding).includes(x)), wall = target ?? prop;
        if (sheet && ['board', 'mirror', 'door', 'locker'].includes(wall ?? '')) { this.perform(a, { ...s, do: 'stick', obj: sheet, to: wall }); break; }
        // what is still in the hands goes on the floor first
        if (prop && PROPS[prop] && s.do === 'press_down' && (this.things[prop!] ? this.last(prop!).by === a : true)) { this.have(a, prop!, 'R'); this.setDown(a, prop!); }
        const n = prop ?? target; if (!n) { a.wait(.5); break; } const was = a.posture, low = !!PROPS[n]; if (low && this.things[n] && this.last(n).by === a) { a.to(.25, { hl: 'desk', hr: 'desk' }); } else { this.go(a, n, how); if (low && was === 'stand') this.posture(a, 'crouch', .4); a.to(.25, low ? { hl: [15, 18, 30], hr: [15, 18, 30] } : { hl: 'fwd', hr: 'fwd' }); }
        const down = s.do === 'press_down'; a.act(down ? 1.2 * slow : 1, (u, t, p) => { if (down) { p.handL[1] -= 4; p.handR[1] -= 4; p.pitch += 5; if (extra) extra(u, t, p); } else { const k = Math.sin(t * 12) * 5 * (1 - u); p.handL[0] += k; p.handR[0] += k; } });
        if (!down && low && this.last(n).pos) this.key(n, { ...this.last(n), t0: a.t - .3, t1: a.t, rot: 0, bounce: 0, wobble: 0, turns: 0, arc: 0 }); if (was === 'stand') { this.posture(a, 'stand', .4); a.to(.2, this.free(a)); } break; }
      case 'fold': { const n = prop ?? 'towel'; this.have(a, n, 'both'); a.to(.3, { hl: [24, 90, 28], hr: [24, 90, 28] }).to(.35 * slow, { hl: [4, 84, 30], hr: [8, 84, 30], headPitch: 16 }).to(.3, { hl: [20, 76, 28], hr: [20, 76, 28] }).to(.35 * slow, { hl: [5, 72, 30], hr: [8, 72, 30] }).wait(.3); break; }
      case 'stack': if (prop && target === 'legpress') { this.load(a, prop); break; } if (prop) { this.have(a, prop, 'R'); const w = this.where(target, a); if (w && target) { this.go(a, target); const under = PROPS[target] ? this.propAt(target, a.t).pos : [w.x, SET[target]?.top ?? 40, w.z + 4] as V3; a.to(.4 * slow, under[1] < 40 && a.posture === 'stand' ? { hip: 40, back: 14, pitch: 44, hr: 'floor' } : { hr: 'low' }); a.t = this.land(prop, a.t, [under[0], under[1] + (PROPS[target] ? PROPS[target].foot : 0) + PROPS[prop].foot, under[2] + 1], { d: .2, rot: 0 }); if (a.posture === 'stand') a.to(.35, { ...a.rest(), back: 0, hl: 'side', hr: 'side' }); } } break;
      case 'hang': if (prop) { this.have(a, prop, 'R'); const mate = this.actors.find(x => x.id === target && x !== a); if (target) this.go(a, target); a.to(.35 * slow, { hr: 'high' });
        if (mate && PROPS[prop].worn) { this.key(prop, { t0: a.t, t1: a.t + .15, by: mate, grip: 'worn' }); this.let(prop); mate.holding.worn = prop; } else { const q = this.where(target, a) ?? { x: a.pose.x + 30, z: 0 }; this.land(prop, a.t, [q.x, SET[target ?? '']?.top ? SET[target!].top! + 14 : 98, q.z + 6], { d: .15, rot: 0 }); } a.wait(.2); back(); } break;
      case 'stuff': if (prop) { this.have(a, prop, 'R'); const w = target && target !== 'user' ? this.where(target, a) : null; if (w) { this.go(a, target); a.to(.35 * slow, { hr: PROPS[target!] ? 'low' : 'fwd', pitch: 18 }); } else a.to(.3, { hr: 'belly', hl: 'belly', headPitch: 20 }); for (let i = 0; i < 3; i++) a.to(.09, { pitch: 24 }, { raw: true }).to(.09, { pitch: 14 }, { raw: true }); this.key(prop, { ...this.last(prop), t0: a.t, t1: a.t, hidden: true }); this.let(prop); back(); } break;
      case 'wrap': { const n = prop ?? 'towel'; this.have(a, n, 'R');
        if (n !== 'towel') { // round and round something else
          if (target && target !== 'self') this.go(a, target); const low = !!target && (this.where(target, a)?.reach === 24 || (SET[target]?.top ?? 99) < 60); if (low && a.posture === 'stand') a.to(.35, { hip: 46, back: 14, pitch: 42 });
          a.to(.2, { hl: low ? [12, 44, 36] : 'fwd', hr: low ? [12, 52, 36] : 'fwd', headPitch: 14 }).act(1.3 * slow, (_u, t, p) => { p.handR[0] += Math.sin(t * 9) * 16; p.handR[2] += Math.cos(t * 9) * 12; p.handR[1] += Math.sin(t * 9) * 4; }); if (a.posture === 'stand') a.to(.35, { ...a.rest(), back: 0 }); back(); break; }
 a.to(.35, { hr: 'belly', hl: 'belly', headPitch: 18 }).to(.4, { hl: 'behind', hr: 'behind' }).act(.6, (_u, t, p) => { p.handL[1] += Math.sin(t * 16) * 3; }); this.key(n, { t0: a.t - .7, t1: a.t - .7, by: a, grip: 'worn', waist: true }); this.let(n); a.holding.worn = n; back(); break; }
      case 'tear': { const n = prop ?? 'paper'; this.have(a, n, 'L'); a.to(.25, { hl: 'desk', hr: 'desk' }); if (n === 'notebook') this.have(a, 'paper', 'R'); a.to(.25 * slow, { hr: [34, 92, 30], hl: [14, 70, 30] }).wait(.4); break; }
      case 'hide': if (prop) { this.have(a, prop, 'R'); a.to(.22, { hr: 'behind', hl: 'behind', headPitch: -6 }).wait(.7); } else { const w = this.where(target, a); if (w) this.walk(a, w.x, -24, 'sneaky'); a.turnTo(0); this.posture(a, 'crouch', .3); } break;
      case 'blow': a.to(.2, { headPitch: 10, pitch: 10, ...(a.holding.L || a.holding.R ? { hr: 'chin' } : {}) }); a.talk.push({ t0: a.t, t1: a.t + .7, v: .5 }); a.fx.push({ t0: a.t, t1: a.t + .8, v: 'breath' }); a.wait(.8); back(); break;
      case 'unroll': if (prop === 'towel') { this.perform(a, { ...s, do: 'show', to: s.to ?? 'user' }); break; } { const n = obj === 'banner' ? 'banner' : 'carpet'; if (n === 'banner') { this.have(a, 'banner', 'both'); a.turnTo(0).to(.35, { hl: 'fwd', hr: 'fwd' }); this.write('banner', s.text, a.t); a.wait(s.text ? 1.8 : .8); } else { this.furnish('carpet', a); up(); this.posture(a, 'crouch', .35); a.to(.6, { x: a.pose.x + (a.home > 0 ? -50 : 50), hl: 'floor', hr: 'floor' }, { extra: shuffle }); } break; }
      case 'say': case 'shout': if (prop) { this.have(a, prop, 'R'); if (prop === 'megaphone' || prop === 'phone') a.to(.25, { hr: [6, 114, 34] }); } face(); a.talk.push({ t0: a.t, t1: a.t + (s.hold ?? 1.2), v: s.do === 'shout' ? 1 : .55 }); a.to(.2, { hr: a.holding.R ? a.hr : s.do === 'shout' ? 'mouth' : 'tell', headPitch: s.do === 'shout' ? -12 : 0 }).wait(clamp(s.hold ?? 1.1, .6, 4)); s.hold = 0; back(.25); break;
      case 'ignore': a.turnTo(a.pose.yaw > 0 ? -50 : 50, .25).to(.3, { headPitch: -14, ...(a.holding.R ? {} : { hl: 'behind', hr: 'behind' }) }).wait(.7); break;
      case 'sleep': this.posture(a, a.posture === 'stand' ? 'sit' : a.posture); a.faces.push({ t0: a.t, t1: 1e9, v: 'sleepy' }); a.to(.9, { headPitch: 30, pitch: 18 }, { ease: 0 }).wait(1); break;
      case 'train': this.train(a, s, times || 3, slow); break;
      case 'stay': case 'wait': case 'freeze': face(); a.wait(s.hold ? 0 : .8); break;
      default: this.missing.push(s.do); a.wait(.5);
    }
    a.locked = false;
  }

  private setDown(a: Actor, name: string): void {
    a.locked = false;
    if (name === 'pulley') { this.key(name, { t0: a.t, t1: a.t, by: a, grip: 'both', hidden: true }); this.let(name); return; }
    if (a.posture === 'stand') a.to(.35, { hip: 44, back: 16, pitch: 50, hl: 'floor', hr: 'floor', knees: .3 });
    const low = name === 'dumbbells' ? 8 : 21, spot = this.ahead(a, 26);
    this.land(name, a.t, [spot[0], PROPS[name]?.foot ?? low, WEIGHTS.includes(name) ? -20 : spot[2]], { d: .2 });
    if (a.posture === 'stand') a.to(.3, { ...a.rest(), back: 0, knees: .15, hl: 'side', hr: 'side' });
  }

  private under(a: Actor, prop: string): void {
    this.have(a, prop, 'R'); a.to(.35, { hr: 'floor', hip: 40, pitch: 40, back: 10 });
    this.key(prop, { t0: a.t, t1: a.t + .15, by: a, grip: 'under' }); this.let(prop); a.holding.under = prop;
  }

  private type(a: Actor, s: Step, slow: number): void {
    this.have(a, 'laptop', 'both'); this.open('laptop', a.t); a.to(.3, a.posture === 'sit' ? { hl: [12, 30, 24], hr: [12, 30, 24], headPitch: 24 } : { hl: 'desk', hr: 'desk', headPitch: 22 });
    a.act(1.5 * slow, (_u, t, p) => { p.handL[1] += Math.max(0, Math.sin(t * 24)) * 5; p.handR[1] += Math.max(0, -Math.sin(t * 24)) * 5; }); this.write('laptop', s.text, a.t - .3); if (s.text) a.wait(1.5);
  }

  /** The real lifts, joints and all. how: 'stuck' stops halfway, 'shaky' trembles. */
  private train(a: Actor, s: Step, reps: number, slow: number): void {
    const stuck = s.how === 'stuck', shaky = s.how === 'shaky' || stuck, kind = s.obj ?? 'squat', d = .8 * slow * Math.sqrt(a.look.tempo);
    const side = a.home > 0 ? -90 : 90, rep = (down: Patch, top: Patch, first = true) => {
      if (first) a.to(.4, top);
      for (let i = 0; i < reps; i++) {
        const last = i === reps - 1, tremor: Extra | undefined = shaky && last ? (_u, t, p) => { const k = Math.sin(t * 44) * 1.6; p.hip += k * .4; p.handL[0] += k; p.handR[0] += k; p.pitch += k * .5; } : undefined;
        a.to(d, down, { raw: true, ease: 0, extra: tremor });
        if (stuck && last) { a.fx.push({ t0: a.t, t1: a.t + 1.5, v: 'sweat' }); a.faces.push({ t0: a.t, t1: a.t + 1.6, v: 'strain' }); a.act(1.4, tremor!); }
        a.to(d * .8, top, { raw: true, ease: 0, extra: tremor }).wait(.08);
      }
    };
    const bar = (n: string) => { if (a.holding.both && a.holding.both !== n) this.setDown(a, a.holding.both); if (a.holding.both !== n) { if (this.things[n]) { this.key(n, { t0: a.t, t1: a.t + .1, by: a, grip: 'both' }); this.let(n); } else { const late = n === 'pulley' || a.t > .9; this.thing(n, { t0: 0, t1: 0, by: a, grip: 'both', hidden: late }); if (late) { this.key(n, { t0: a.t, t1: a.t, by: a, grip: 'both' }); } } a.holding.both = n; } };
    const clear = () => { for (const h of ['R', 'L'] as const) if (a.holding[h] && !HEAVY.includes(a.holding[h]!)) this.setDown(a, a.holding[h]!); }; // nobody deadlifts with a laptop in one hand
    const one = () => a.holding.R === 'dumbbell' || a.holding.both === 'dumbbell';
    const bells = () => { clear(); for (const h of ['R', 'L', 'both'] as const) if (HEAVY.includes(a.holding[h] ?? '')) { this.key(a.holding[h]!, { t0: a.t, t1: a.t, by: a, grip: h, hidden: true }); delete a.holding[h]; } bar('dumbbells'); }, stand = () => { if (a.posture !== 'stand') this.posture(a, 'stand'); };
    switch (kind) {
      case 'squat': case 'goblet_squat': stand(); if (kind === 'squat') bar('barbell_back'); else if (!a.holding.both) this.have(a, 'dumbbell', 'both'); a.turnTo(side * .72); { const h: Hand = kind === 'squat' ? 'rackpos' : 'chest'; rep({ hip: 28, back: 17, pitch: 38, headPitch: -26, knees: .3, hl: h, hr: h }, { hip: 72, back: 0, pitch: 5, headPitch: -2, footL: [14, 4, 0], footR: [-14, 4, 0], hl: h, hr: h }); } break;
      case 'deadlift': case 'rdl': stand(); clear(); if (one() || a.holding.both === 'two_dumbbells') bells(); else bar('barbell'); a.turnTo(side * .8); rep({ hip: kind === 'rdl' ? 58 : 46, back: 24, pitch: 72, headPitch: -28, hl: [17, kind === 'rdl' ? 34 : 24, 8], hr: [17, kind === 'rdl' ? 34 : 24, 8] }, { hip: 72, back: 0, pitch: 2, headPitch: 0, hl: [17, 60, 14], hr: [17, 60, 14] }); break;
      case 'split_squat': case 'lunge': stand(); bells(); a.turnTo(side * .85); rep({ hip: 36, footL: [9, 4, 24], footR: [-9, 6, -34], pitch: 10, hl: [23, 26, 4], hr: [23, 26, 4], knees: 0 }, { hip: 61, footL: [9, 4, 24], footR: [-9, 6, -34], pitch: 6, hl: [23, 50, 4], hr: [23, 50, 4], knees: 0 }); break;
      case 'bench': case 'floor_press': case 'dumbbell_bench': stand(); { const y = kind === 'floor_press' ? 0 : 34; if (y) { const w = this.where('bench', a)!; this.walk(a, w.x, w.z + 6); } a.turnTo(90); this.posture(a, 'lie', .5, y ? { y, footL: [13, 32, -34], footR: [-13, 32, -34] } : { footL: [12, 28, 2], footR: [-12, 28, 2] }); if (kind === 'bench') bar('barbell'); else bells(); rep({ hl: 'rackpos', hr: 'rackpos' }, { hl: 'press', hr: 'press' }); } break;
      case 'row': stand(); bar(s.text === 'dumbbells' ? 'dumbbells' : 'barbell'); a.turnTo(side * .8); { const base: Patch = { hip: 58, back: 20, pitch: 62, headPitch: -22 }; rep({ ...base, hl: 'belly', hr: 'belly' }, { ...base, hl: [17, 34, 14], hr: [17, 34, 14] }); } break;
      case 'press': case 'shoulder_press': stand(); bells(); a.turnTo(0); rep({ hl: [38, 116, 8], hr: [38, 116, 8] }, { hl: [27, 172, 2], hr: [27, 172, 2], pitch: -2 }); break;
      case 'curl': { const sat = ['sit', 'seat'].includes(a.posture), single = one(); if (!sat) stand(); if (single) { clear(); if (a.holding.both) { this.key('dumbbell', { t0: a.t, t1: a.t + .1, by: a, grip: 'R' }); this.let('dumbbell'); delete a.holding.both; a.holding.R = 'dumbbell'; } } else bells(); if (!sat) a.turnTo(side * .4);
        const y = a.pose.hip + (sat ? 8 : 0), low: Hand = [20, y - 13, 14], high: Hand = [19, y + 25, 24]; rep(single ? { hr: low } : { hl: low, hr: low }, single ? { hr: high } : { hl: high, hr: high }); break; }
      case 'pulldown': stand(); { const w = this.where('machine', a)!; this.walk(a, w.x, -8); a.turnTo(0); this.posture(a, 'seat', .4, { y: -2 }); a.to(.3, { hl: [34, 132, 10], hr: [34, 132, 10] }); bar('pulley'); rep({ hl: [30, 98, 14], hr: [30, 98, 14], pitch: -8 }, { hl: [34, 132, 10], hr: [34, 132, 10], pitch: 0 }); } break;
      case 'leg_press': this.recline(a); { rep(SOLES(0), SOLES(1)); } break;
      case 'seated_row': stand(); { const w = this.where('rower', a)!, f = this.spots['rower'].flip; this.walk(a, w.x - 36 * f, 4); a.turnTo(90 * f); this.posture(a, 'seat', .4, { y: -8, footL: [11, 30, 60], footR: [-11, 30, 60], hl: 'low', hr: 'low' }); if (!this.things['handle']) this.thing('handle', { t0: 0, t1: 0, by: a, grip: 'both', hidden: true }); this.key('handle', { t0: a.t, t1: a.t, by: a, grip: 'both' }); a.holding.both = 'handle'; rep({ pitch: -10, hl: 'belly', hr: 'belly' }, { pitch: 20, hl: [9, 70, 62], hr: [9, 70, 62] }); this.key('handle', { t0: a.t, t1: a.t, by: a, grip: 'both', hidden: true }); this.let('handle'); } break;
      case 'plank': stand(); a.turnTo(side, .3).to(.6, { tilt: 80, hip: 72, y: 10, ...(this.actors.length > 1 ? { x: Math.sign(a.home || 1) * 100 } : {}), pitch: 0, headPitch: -20, hl: [16, 100, 34], hr: [16, 100, 34], footL: [8, 4, 0], footR: [-8, 4, 0] }).act(1 + reps * .4, (_u, t, p) => { if (shaky) p.y += Math.sin(t * 40) * 1.2; }); a.posture = 'prone'; break;
      default: this.missing.push(kind);
    }
  }

  // ---------------------------------------------------------------- what things do on their own

  private happen(s: Step, t: number): number {
    const name = s.who === 'trophy' && s.do === 'break' ? 'trophy' : s.who;
    if (SET[name]) { // furniture gives way
      const spot = this.furnish(name, this.actors[0]) as { x: number; z: number; flip: number; mover?: PropKey[] };
      const m = spot.mover ??= [{ t0: 0, t1: 0, pos: [spot.x, 0, spot.z] }];
      if (s.do === 'fall' || s.do === 'tip') { m.push({ t0: t, t1: t + .4, pos: [spot.x, 0, spot.z], rot: s.do === 'tip' || SET[name].wide > 90 ? 11 : 84 }); for (const a of this.actors) if (a.pose.y > 4 && Math.abs(a.pose.x - spot.x) < 40) { a.t = t; a.to(.35, { x: spot.x + (s.do === 'fall' ? 46 : 8), y: 0, hip: 13, pitch: -24, footL: [12, 20, 38], footR: [-12, 6, 40], hl: [26, 6, -24], hr: [26, 6, -24] }, { raw: true, ease: 0 }); a.posture = 'sit'; a.fx.push({ t0: a.t - .05, t1: a.t + .4, v: 'impact' }); } return t + .8; }
      if (s.do === 'shake' || s.do === 'wobble') { m.push({ t0: t, t1: t + 1, pos: [spot.x, 0, spot.z], wobble: 1 }, { t0: t + 1, t1: t + 1, pos: [spot.x, 0, spot.z] }); return t + 1; }
      return t + .3;
    }
    if (!PROPS[name]) { this.missing.push(name); return t; }
    if (!this.things[name]) this.where(name, this.actors[0]);
    const now = this.propAt(name, t).pos, near = this.where(s.to, this.actors[0]), foot = PROPS[name].foot, holder = this.last(name).by, x = clamp(now[0], -170, 170), dir = near && s.to !== 'user' ? Math.sign(near.x - x) || 1 : x > 40 ? -1 : 1;
    const floor = (dx: number, dz = 0): V3 => [x + dx, foot, clamp(now[2] + dz, 14, 34)];
    if (s.text) this.things[name].text.push({ t0: t, t1: 1e9, v: s.text });
    switch (s.do) {
      case 'roll': case 'slide': case 'slip': case 'run_away': { const dist = near && s.to !== 'user' ? near.x - dir * 22 - x : dir * (s.how === 'small' ? 34 : 92), d = clamp(Math.abs(dist) / 80, .5, 1.6); const start = now[1] > foot + 6 ? this.land(name, t, floor(dir * 10), { d: .28 }) : t; return this.land(name, start, floor(dist, s.to === 'user' ? 16 : 0), { d, turns: s.do === 'roll' || PROPS[name].round ? dist / 60 : 0, rot: 0 }); }
      case 'fall': case 'drop': case 'tip': { const end = this.land(name, t, floor(s.do === 'tip' ? 8 : dir * 14), { d: .36, bounce: 1, rot: name === 'balloon' ? 0 : 88 * dir }); if (holder) this.surprise(holder, end); return end + .15; }
      case 'hit': { const w = this.actors.find(a => a.id === s.to) ?? holder ?? this.actors[0]; this.let(name); const head: V3 = [w.pose.x, w.pose.hip + 108, w.pose.z + 10]; this.key(name, { t0: t, t1: t + .3, pos: head, turns: .5 }); w.t = Math.max(w.t, t + .28); w.fx.push({ t0: t + .28, t1: t + 1.1, v: 'stars' }); w.faces.push({ t0: t + .28, t1: t + 1.2, v: 'dizzy' }); w.to(.12, { headPitch: 22, hip: w.pose.hip - 6 }, { raw: true }).to(.3, { headPitch: 0, hip: w.pose.hip + 6 }); return this.land(name, t + .3, [w.pose.x + (w.home > 0 ? -30 : 30), foot, 26], { d: .4, bounce: 1, rot: 80 }); }
      case 'break': { this.thing('trophy_cup', { t0: 0, t1: 0, hidden: true, pos: now }); if (name === 'trophy') { this.last(name).broken = true; const k = this.last(name); this.key(name, { ...k, t0: t, t1: t + .01, broken: true }); this.key('trophy_cup', { t0: t, t1: t, pos: [now[0], now[1] + 14, now[2] + 2] }); return this.land('trophy_cup', t, [x + dir * 44, 6, 28], { d: .6, bounce: 1, turns: .8 * dir }); } return this.land(name, t, floor(10), { d: .35, rot: 80 }); }
      case 'fly': case 'float': this.let(name);
        if (s.do === 'fly' && name !== 'balloon') { // up, over and down again, all of it in the picture
          const w = this.actors[0]; this.key(name, { t0: t, t1: t + .5, pos: [x + 20 * dir, 172, clamp(now[2], 14, 34)], turns: .5 * dir });
          return this.land(name, t + .5, [clamp(x + 58 * dir, -150, 150), foot, w.pose.z + 24], { d: .5, bounce: 1, rot: 0 }) + .2;
        }
        this.key(name, { t0: t, t1: t + (s.do === 'float' ? 2 : .9), pos: [x + 34 * dir, 250, now[2]], turns: s.do === 'fly' && name !== 'balloon' ? 1 : 0, wobble: 1 }); return t + (s.do === 'float' ? 1.4 : .9);
      case 'bounce': return this.land(name, t, floor(dir * 26), { d: .8, arc: 26, bounce: 2 });
      case 'spin': { const k = { ...this.last(name) }; this.key(name, { ...k, t0: t, t1: t + 1.7, pos: k.by ? undefined : now, spin: true, turns: 0, arc: 0 }); this.key(name, { ...k, t0: t + 1.7, t1: t + 1.7, pos: k.by ? undefined : now, spin: false, turns: 0, arc: 0 }); return t + 1.8; }
      case 'cover': { // comes down over somebody, who is then a shape under a cloth
        const w = this.actors.find(a => a.id === s.to) ?? holder ?? this.actors[0]; this.let(name); w.t = Math.max(w.t, t + .3); this.key(name, { t0: t, t1: t + .34, by: w, grip: 'head', drape: true }); w.holding.head = name; w.to(.15, { hip: w.pose.hip - 7, hl: 'side', hr: 'side' }).act(1, (u, tt, p) => { p.side += Math.sin(tt * 9) * 6 * (1 - u); }).to(.2, { hip: w.pose.hip + 7 }); return w.t; }
      case 'swing': case 'shake': case 'tick': case 'wobble': { const k = { ...this.last(name) }; this.key(name, { ...k, t0: t, t1: t + 1.2, pos: k.by ? undefined : now, wobble: s.do === 'shake' ? 2 : 1 }); this.key(name, { ...k, t0: t + 1.2, t1: t + 1.2, pos: k.by ? undefined : now, wobble: 0 }); return t + 1.2; }
      case 'stop': case 'stay': case 'appear': if (s.text) this.write(name, s.text, t); return t + (s.text ? 1.9 : .5);
      default: this.missing.push(s.do); return t;
    }
  }

  private surprise(a: Actor, t: number): void { a.t = Math.max(a.t, t - .1); a.faces.push({ t0: a.t, t1: a.t + 1, v: 'shock' }); a.to(.15, { headPitch: 20 }, { raw: true }); }

  // ---------------------------------------------------------------- pictures

  private bodyAt(a: Actor, T: number) {
    const p = a.sample(T), breath = Math.sin(T * (a.id === 'kai' ? 1.5 : a.id === 'juno' ? 3.4 : 2.3) + a.home) * 1.1;
    p.pitch -= breath * .8; p.headPitch += breath * .6; p.handL[1] += breath * .6; p.handR[1] += breath * .6;
    if (a.id === 'juno' && a.posture === 'stand' && Math.abs(p.tilt) < 5 && p.hip > 69) p.hip -= Math.abs(Math.sin(T * 3.4)) * 2.2;
    return { pose: p, body: solve(p, a.look) };
  }

  private propAt(name: string, T: number, depth = 0): { pos: V3; rot: number; key: PropKey } {
    const ks = this.things[name].keys; let i = 0;
    for (let j = 1; j < ks.length; j++) if (ks[j].t0 <= T) i = j;
    const k = ks[i], still = (key: PropKey, t: number): { pos: V3; rot: number } => {
      if (key.sled) { const q = this.sledAt(t); return { pos: [q.x + SLED.shelf[0] * q.flip, q.y + SLED.shelf[1] + PROPS[name].foot, this.spots['legpress'].z + 2], rot: 0 }; }
      if (!key.by) return { pos: key.pos ?? [0, 0, 0], rot: key.rot ?? 0 };
      const { body: b, pose: p } = this.bodyAt(key.by, t), L = b.armL[2], R = b.armR[2], s = key.by.look.height, mid: V3 = [(L[0] + R[0]) / 2, (L[1] + R[1]) / 2, (L[2] + R[2]) / 2 + 3];
      const [ux, uy] = [b.headUp[0], b.headUp[1] - b.headUp[2] * .3], lean = Math.atan2(ux, uy) / DEG;
      if (key.grip === 'L') return { pos: add(L, [0, 2, 5]), rot: key.rot ?? 0 };
      if (key.grip === 'both') return { pos: mid[1] > b.head[1] ? add(mid, [0, 8, 26]) : mid, rot: key.rot ?? (name === 'banner' ? Math.atan2(-(b.armL[2][1] - b.armR[2][1]), b.armL[2][0] - b.armR[2][0]) / DEG * (Math.abs(L[0] - R[0]) > 20 ? 1 : 0) : 0) };
      if (key.grip === 'head') { const top = add(b.head, b.headUp, 25 * s + PROPS[name].foot); return { pos: add(top, [0, 0, 2]), rot: lean }; }
      if (key.grip === 'lap') { // on the thighs; the second thing on top of the first
        const below = Object.keys(this.things).filter(n => n !== name && PROPS[n] && this.things[n].keys.some(q => q.grip === 'lap' && q.by === key.by && q.t0 < key.t0 && q.t0 <= t) && this.things[n].keys.filter(q => q.t0 <= t).pop()?.grip === 'lap').reduce((h, n) => h + PROPS[n].foot + 8, 0), k: V3 = [(b.legL[1][0] + b.legR[1][0]) / 2, (b.legL[1][1] + b.legR[1][1]) / 2, (b.legL[1][2] + b.legR[1][2]) / 2];
        return { pos: add([mix(b.hip[0], k[0], .62), Math.max(b.hip[1], mix(b.hip[1], k[1], .62)) + 6 + PROPS[name].foot + below, mix(b.hip[2], k[2], .62) + 6], [0, 0, 0]), rot: 0 };
      }
      if (key.grip === 'under') return { pos: [p.x, PROPS[name].foot - 2, p.z + 2], rot: 0 };
      return { pos: add(R, [0, 2, 5]), rot: key.rot ?? (name === 'balloon' ? -30 * (b.armR[0][0] <= b.neck[0] ? 1 : -1) : 0) };
    };
    const end = still(k, T); let { pos, rot } = end;
    const u = k.t1 > k.t0 ? clamp((T - k.t0) / (k.t1 - k.t0), 0, 1) : 1;
    if (u < 1 && i > 0 && depth < 4) {
      const was = this.propAt(name, k.t0 - .001, depth + 1), fall = k.pos && k.pos[1] < was.pos[1] - 12, e = k.by ? u : fall && !k.arc ? u * u : u * (2 - u), h = k.pos && !k.arc && fall ? u : e;
      pos = [mix(was.pos[0], end.pos[0], h), mix(was.pos[1], end.pos[1], e) + (k.arc ?? 0) * Math.sin(Math.PI * u), mix(was.pos[2], end.pos[2], h)];
      rot = mix(was.rot, end.rot + (k.turns ?? 0) * 360, e);
    } else if (k.bounce && T < k.t1 + .5) { const v = (T - k.t1) / .25; pos = add(pos, [0, Math.max(0, Math.abs(Math.sin(Math.PI * Math.min(2, v))) * (v < 1 ? 12 : 4)), 0]); }
    if (k.turns && u >= 1 && PROPS[name]?.round) rot = end.rot + ((k.turns * 360) % 360);
    if (k.wobble && (u < 1 || k.by)) rot += Math.sin(T * (k.wobble > 1 ? 30 : 7)) * (k.wobble > 1 ? 7 : 11);
    return { pos, rot, key: k };
  }

  private frame(): void {
    let lo = 1e9, hi = -1e9, top = 188; const see = (x: number, w: number) => { lo = Math.min(lo, x - w); hi = Math.max(hi, x + w); };
    for (const s of Object.entries(this.spots)) see(s[1].x, SET[s[0]].wide / 2 + 4);
    for (let t = 0; t <= this.length; t += .2) for (const a of this.actors) { const { body: b, pose: p } = this.bodyAt(a, t); see(p.x, 34); for (const q of [b.head, b.armL[2], b.armR[2], b.legL[2], b.legR[2]]) see(q[0], q === b.head ? 26 : 12); top = Math.max(top, b.head[1] + 30, b.armL[2][1] + 10, b.armR[2][1] + 10); for (const n of Object.keys(this.things)) if (PROPS[n]) { const k = this.propAt(n, t); if ((k.key.sled || k.key.by && k.key.grip !== 'worn')) top = Math.max(top, k.pos[1] + (TALL[n] ?? 36)); } }
    if (this.spots['clock']) top = Math.max(top, 236);
    for (const n of Object.keys(this.things)) if (PROPS[n]) for (const k of this.things[n].keys) if (k.pos && !k.hidden) see(k.pos[0], n === 'banner' ? 44 : 18);
    if (this.spots['machine']) top = Math.max(top, 208);
    const mid = (lo + hi) / 2, half = Math.max(118, (hi - lo) / 2 + 8);
    this.box = [mid - half, mid + half]; this.tall = Math.min(330, top + 44);
  }

  /** The part of the stage the scene needs, for pages that place the camera themselves. */
  get view(): { box: [number, number]; tall: number } { return { box: this.box, tall: this.tall }; }

  /** One frame, as the inside of an <svg> of the given size. Pass Infinity for the last picture. */
  render(time: number, W = 390, H = 290): string {
    const T = this.moment(time), scale = Math.min(W / (this.box[1] - this.box[0]), H / this.tall), cx = (this.box[0] + this.box[1]) / 2, floorY = H - 34 * scale - (H - this.tall * scale) * .32;
    const inset = this.insets.filter(i => T >= i.t0 && T < i.t1).pop();
    return `<g transform="translate(${W / 2} ${floorY.toFixed(1)}) scale(${scale.toFixed(3)}) translate(${(-cx).toFixed(1)} 0)"><path d="M-900 -14H900" stroke="#d6d6d6" stroke-width="2"/>${this.drawn(T)}</g>${inset ? this.card(inset, T, W, H) : ''}`;
  }

  /** The same moment without a floor or a camera, for pages where they stand on something else. The floor is at y = 0. */
  figures(time: number): string { return this.drawn(this.moment(time)); }

  private moment(time: number): number { return Math.min(Math.max(0, time * this.rate), this.length); }

  private drawn(T: number): string {
    const parts: Part[] = [], put = (q: V3, inner: string, z = q[2], rot = 0, k = 1) => { const [x, y] = project(q); parts.push({ z, svg: `<g transform="translate(${x.toFixed(1)} ${y.toFixed(1)})${rot ? ` rotate(${rot.toFixed(1)})` : ''}${k !== 1 ? ` scale(${k})` : ''}">${inner}</g>` }); };
    const text = at(this.board, T) ?? '';
    for (const [n, s] of Object.entries(this.spots)) {
      const m = s.mover; let x = m ? m[0].pos![0] : s.x, rot = 0;
      if (m) for (let i = 1; i < m.length; i++) if (T >= m[i].t0) { const u = m[i].t1 > m[i].t0 ? clamp((T - m[i].t0) / (m[i].t1 - m[i].t0), 0, 1) : 1; x = mix(m[i - 1].pos![0], m[i].pos![0], u); rot = mix(m[i - 1].rot ?? 0, m[i].rot ?? 0, u * u); if (m[i].wobble && u < 1) rot += Math.sin(T * 26) * 3; }
      if (n === 'clock' && T >= this.clockGone) continue;
      const flat = ['mat', 'carpet', 'hoop'].includes(n), front = n === 'ribbon';
      put([x, 0, s.z], SET[n].art(s.flip, n === 'board' ? text : n === 'ribbon' ? (T >= this.cutAt ? 'cut' : undefined) : this.things['pulley'] ? 'busy' : n === 'mat' && at(this.lifted, T) ? 'lifted' : undefined), flat ? -90 : front ? 60 : s.z - (n === 'bench' || n === 'stool' || n === 'box' ? 6 : 12), rot);
    }
    if (this.spots['legpress']) { const q = this.sledAt(T); put([q.x, q.y, 0], `<g transform="scale(${q.flip} 1)">${SLED.art}</g>`, this.spots['legpress'].z - 11); }
    let marks = '';
    for (const a of this.actors) {
      const { body: b, pose: p } = this.bodyAt(a, T), worn = Object.keys(this.things).filter(n => { const k = this.things[n] && PROPS[n] ? this.propAt(n, T).key : null; return k?.by === a && k.grip === 'worn'; }).map(n => { const k = this.propAt(n, T).key; return k.waist ? 'apron' : k.blind ? 'blindfold' : PROPS[n].worn; });
      const face = at(a.faces, T) ?? 'calm', blink = (T * 1000 + a.home * 37) % 3400 < 130, open = (at(a.talk, T) ?? 0) * (.5 + .5 * Math.abs(Math.sin(T * 13)));
      const drawn = drawBody(a.id, b, face, { blink, open, wear: worn.filter((w): w is Wear => !!w && w !== 'cape' && w !== 'medal' && w !== 'apron'), apron: worn.includes('apron'), cape: worn.includes('cape'), medal: worn.includes('medal') });
      const base = p.z; parts.push(...drawn.map(d => ({ z: base + (d.z - base) * .5, svg: d.svg })));
      const wide = Math.abs(p.tilt) > 40 ? 62 : 24; parts.push({ z: -80, svg: `<ellipse cx="${b.hip[0].toFixed(1)}" cy="${(p.z * .3 + 5).toFixed(1)}" rx="${wide}" ry="6" fill="#000" opacity=".08"/>` });
      if (this.spots['mirror']) parts.push({ z: this.spots['mirror'].z - 11, svg: this.reflect(a, p, face, worn) });
      const v = at(a.fx, T); if (v) { const m = a.fx.filter(f => T >= f.t0 && T < f.t1).pop()!; marks += this.effect(v, project(b.head), T - m.t0, b.headFwd[0] < -.3 ? -1 : 1, project(v === 'puff' || v === 'impact' ? (v === 'puff' && p.hip < 45 ? [b.hip[0], 6, b.hip[2]] as V3 : Math.abs(p.tilt) > 40 || p.hip < 20 ? b.hip : b.armR[2]) : b.head)); }
    }
    for (const n of Object.keys(this.things)) {
      const q = this.propAt(n, T); if (q.key.hidden || q.key.grip === 'worn') continue;
      if (n.startsWith('barbell') || n === 'dumbbells' || n === 'pulley') { this.weight(n, q.key, T, put); continue; }
      const art = q.key.broken && PROPS[n].broken ? PROPS[n].broken! : PROPS[n].art, base = q.key.by ? q.key.by.sample(T).z : q.pos[2];
      const said = at(this.things[n].text, T);
      if (q.key.drape && T >= q.key.t1) { put(add(q.pos, [0, 0, 0]), `<path d="M-19 8Q0-8 19 8Q30 40 38 116Q26 108 18 117Q8 108 0 117Q-9 108-18 117Q-27 108-38 116Q-30 40-19 8z" fill="#fff" stroke="#000" stroke-width="2.600" stroke-linejoin="round"/><path d="M-14 40Q-20 76-20 100M12 36Q20 76 19 102" fill="none" stroke="#000" stroke-width="1.500" stroke-linecap="round"/>`, base + 70, 0, 1.12); continue; }
      if (n === 'handle') { const m = this.spots['rower'], [x, y] = project(q.pos); parts.push({ z: base - 2, svg: `<path d="M${m.x + 66 * m.flip} -52L${x.toFixed(1)} ${y.toFixed(1)}" stroke="#000" stroke-width="2"/>` }); }
      const paper = n === 'sign' ? `<g transform="translate(0 -28)">${lines(this.signs[n] ?? '', 5, 10)}</g>` : n === 'banner' && said ? `<g>${lines(said, 9, 9)}</g>` : '';
      const behind = q.key.by && q.key.by.hr === 'behind' && q.key.grip === 'R';
      put(q.pos, q.key.spin ? `<g transform="scale(${Math.cos(T * 15).toFixed(2)} 1)">${art}</g>` : art + paper, q.key.by ? base + (behind ? -14 : (q.pos[2] - base) * .5 + 8) : q.pos[2] < -40 ? -50 : q.pos[2] - (q.pos[1] > 90 ? 30 : 0), q.rot, 1.12);
    }
    parts.sort((p, q) => p.z - q.z);
    return `${this.spots['mirror'] ? this.mirrorClip() : ''}${parts.map(p => p.svg).join('')}${marks}`;
  }

  private mirrorClip(): string { const s = this.spots['mirror'], x = s.x; return `<clipPath id="glass"><path transform="translate(${x} ${(s.z * .3).toFixed(1)}) scale(${s.flip} 1)" d="M-14 2L16-10V-173L-14-159z"/></clipPath>`; }

  /** What the mirror shows: the same body, turned round, a little smaller. */
  private reflect(a: Actor, p: Pose, face: Face, worn: (string | undefined)[]): string {
    const s = this.spots['mirror'], q = clone(p); q.x = 0; q.z = 0; q.yaw = -p.yaw;
    const gap = Math.abs(s.x - p.x); if (gap > 130) return '';
    const b = solve(q, a.look), inner = drawBody(a.id, b, face, { medal: worn.includes('medal') }).sort((m, n) => m.z - n.z).map(m => m.svg).join('');
    return `<g clip-path="url(#glass)" opacity=".5"><g transform="translate(${(s.x + s.flip * (gap - 84) * .4).toFixed(1)} -8) scale(.8)">${inner}</g></g>`;
  }

  private weight(n: string, key: PropKey, T: number, put: (q: V3, s: string, z?: number, r?: number, k?: number) => void): void {
    if (!key.by) {
      const [x, y, z] = this.propAt(n, T).pos, plate = '<ellipse rx="5" ry="21" fill="#6b6b6b" stroke="#000" stroke-width="2.400"/>';
      put([x, y, z], n === 'dumbbells' ? `<g transform="translate(-20 0)">${BELL}</g><g transform="translate(20 0)">${BELL}</g>` : `<path d="M-68 0H68" stroke="#000" stroke-width="4.500" stroke-linecap="round"/><g transform="translate(-60 0)">${plate}</g><g transform="translate(60 0)">${plate}</g>`, z);
      return;
    }
    const { body: b, pose: p } = this.bodyAt(key.by, T), side = Math.abs(Math.sin(p.yaw * DEG)), disc = (r: number, w: number) => `<ellipse rx="${(mix(w, r, side)).toFixed(1)}" ry="${r}" fill="#6b6b6b" stroke="#000" stroke-width="2.400"/><ellipse rx="${(mix(w, r, side) * .5).toFixed(1)}" ry="${r * .5}" fill="none" stroke="#fff" stroke-width="1.500"/>`;
    if (n === 'dumbbells') { for (const h of [b.armL[2], b.armR[2]]) put(h, `<g transform="scale(${(1 - side * .4).toFixed(2)} 1)">${BELL}</g>`, p.z + (h[2] - p.z) * .5 + 6); return; }
    if (n === 'pulley') { const m = this.spots['machine'], [x, y] = project(add(b.armL[2], [12, 0, 0])), [x0, y0] = project(add(b.armR[2], [-12, 0, 0])), mx = (x + x0) / 2, my = (y + y0) / 2 - 12; put([0, 0, 0], `<path d="M${m.x} ${-206 + m.z * .3}L${mx.toFixed(1)} ${my.toFixed(1)}" stroke="#000" stroke-width="2"/><path d="M${x0.toFixed(1)} ${y0.toFixed(1)}Q${mx.toFixed(1)} ${(my - 8).toFixed(1)} ${x.toFixed(1)} ${y.toFixed(1)}" fill="none" stroke="#000" stroke-width="5" stroke-linecap="round"/>`, p.z - 6); return; }
    const grip: V3 = n === 'barbell_back' ? add(b.neck, b.fwd, -9) : [(b.armL[2][0] + b.armR[2][0]) / 2, (b.armL[2][1] + b.armR[2][1]) / 2, (b.armL[2][2] + b.armR[2][2]) / 2];
    const l = b.hipLeft, e1 = add(grip, l, 62), e2 = add(grip, l, -62), [x1, y1] = project(e1), [x2, y2] = project(e2), rod = (z: number) => z;
    put([0, 0, 0], `<path d="M${x1.toFixed(1)} ${y1.toFixed(1)}L${x2.toFixed(1)} ${y2.toFixed(1)}" stroke="#000" stroke-width="4.500" stroke-linecap="round"/>`, rod(p.z + (n === 'barbell_back' ? -4 : 6)));
    for (const e of [e1, e2]) put(add(e, l, 0), disc(21, 5), p.z + (e[2] > grip[2] ? 40 : -40));
  }

  private effect(v: string, head: [number, number], t: number, d: number, spot: [number, number]): string {
    const [x, y] = head, I = 'stroke="#000" stroke-linecap="round" stroke-linejoin="round"', pop = Math.min(1, t * 7), big = (c: string, s = 30) => `<text x="${x + 30 * d}" y="${y - 18}" font-size="${(s * pop).toFixed(1)}" font-weight="800" text-anchor="middle">${c}</text>`;
    if (/^n\d/.test(v)) return big(v.slice(1), 28);
    switch (v) {
      case 'question': return big('?'); case 'exclaim': return big('!'); case 'note': return big('♪', 26);
      case 'zzz': return [0, 1, 2].map(i => `<text x="${x + 22 + i * 11}" y="${y - 14 - i * 13 - ((t * 9) % 6)}" font-size="${11 + i * 4}" font-weight="800">z</text>`).join('');
      case 'bulb': return `<g transform="translate(${x} ${y - 46}) scale(${pop})"><path d="M-9-6a9 9 0 1 1 18 0c0 5-4 6-4 11h-10c0-5-4-6-4-11z" fill="#F2B84B" ${I} stroke-width="2.200"/><path d="M-4 9h8M0-20v-6M-15-14l-5-4M15-14l5-4" ${I} stroke-width="2.200"/></g>`;
      case 'sweat': return [0, 1, 2].map(i => { const u = (t * 1.3 + i / 3) % 1, s = i % 2 ? 1 : -1; return `<path transform="translate(${(x + s * (18 + u * 16)).toFixed(1)} ${(y - 12 - 14 * Math.sin(u * 2.6) + u * 18).toFixed(1)})" d="M0-6q6 8 0 9q-6-1 0-9z" fill="#bfe0ff" ${I} stroke-width="1.500" opacity="${(1 - u * .7).toFixed(2)}"/>`; }).join('');
      case 'stars': return [0, 1, 2].map(i => { const w = t * 5 + i * 2.1; return `<path transform="translate(${(x + Math.cos(w) * 26).toFixed(1)} ${(y - 32 + Math.sin(w) * 7).toFixed(1)})" d="M0-6l1.800 4 4.200.4-3.200 2.800 1 4.200L0 3.200l-3.800 2.200 1-4.200L-6-1.600l4.200-.4z" fill="#F2B84B" ${I} stroke-width="1.400"/>`; }).join('');
      case 'sparkle': return [[-30, -20], [32, -26], [27, 14]].map(([a, b], i) => { const s = Math.abs(Math.sin(t * 5 + i * 1.2)); return `<path transform="translate(${x + a} ${y + b}) scale(${s.toFixed(2)})" d="M0-10q1.500 8.500 10 10q-8.500 1.500-10 10q-1.500-8.500-10-10q8.500-1.500 10-10z" fill="#F2B84B" ${I} stroke-width="1.800"/>`; }).join('');
      case 'breath': return [0, 1, 2].map(i => `<path d="M${x + d * (20 + i * 9 + t * 14)} ${y + 14 + (i - 1) * 6}q${d * 5}-3 ${d * 10} 0" fill="none" ${I} stroke-width="2"/>`).join('');
      case 'impact': { const [a, b] = spot, r = 12 + Math.min(1, t * 6) * 12; return t > .4 ? '' : [0, 45, 90, 135, 180, 225, 270, 315].map(g => `<path d="M${(a + Math.cos(g * DEG) * r).toFixed(1)} ${(b + Math.sin(g * DEG) * r).toFixed(1)}L${(a + Math.cos(g * DEG) * (r + 9)).toFixed(1)} ${(b + Math.sin(g * DEG) * (r + 9)).toFixed(1)}" ${I} stroke-width="2.600"/>`).join(''); }
      case 'puff': { const [a, b] = spot; return [-1, 0, 1].map(i => `<circle cx="${a + i * (14 + t * 22)}" cy="${b - Math.abs(i) * 3 - t * 8}" r="${(6 + t * 5).toFixed(1)}" fill="#fff" ${I} stroke-width="1.800" opacity="${Math.max(0, 1 - t).toFixed(2)}"/>`).join(''); }
      case 'confetti': return Array.from({ length: 16 }, (_, i) => { const u = Math.min(1, t * 1.1), g = (i * 137) % 360, r = (30 + (i * 29) % 52) * Math.min(1, t * 4); return `<rect x="-3" y="-2" width="6" height="4" transform="translate(${(x + Math.cos(g * DEG) * r).toFixed(1)} ${(y - 26 - Math.abs(Math.sin(g * DEG)) * r * .7 + u * u * 74).toFixed(1)}) rotate(${((t * 260 + i * 50) % 360).toFixed(0)})" fill="${['#F2B84B', '#D9563F', '#3E7BFA', '#3E9B6E'][i % 4]}" stroke="#000" stroke-width="1" opacity="${(1 - Math.max(0, u - .7) * 2.5).toFixed(2)}"/>`; }).join('');
      default: return [-1, 1].map(i => `<path d="M${x + i * 32} ${y - 14}q${i * 5} 6 0 12t0 12" fill="none" ${I} stroke-width="2"/>`).join('');
    }
  }

  /** A close-up of what is written, so that a joke on paper can be read. */
  private card(i: Inset, T: number, W: number, H: number): string {
    const k = curve(clamp((T - i.t0) / .22, 0, 1), 1) * clamp((i.t1 - T) / .12, 0, 1), dark = i.kind === 'laptop', w = Math.min(W * .82, 296), h = i.text.length > 13 ? 92 : 70, size = i.text.length > 13 ? 19 : 22;
    const body = i.kind === 'notebook' ? `<path d="M${-w / 2 + 20} ${-h / 2}V${h / 2}" stroke="#D9563F" stroke-width="1.500"/>${[-16, 0, 16].map(y => `<circle cx="${-w / 2 + 10}" cy="${y * 1.300}" r="3" fill="#000"/>`).join('')}` : i.kind === 'banner' ? `<path d="M${-w / 2} ${-h / 2 - 8}V${h / 2 + 8}M${w / 2} ${-h / 2 - 8}V${h / 2 + 8}" stroke="#000" stroke-width="7" stroke-linecap="round"/>` : '';
    return `<g transform="translate(${W / 2} ${H - (i.text.length > 13 ? 54 : 44)}) scale(${k.toFixed(3)}) rotate(${i.kind === 'paper' || i.kind === 'notebook' ? -2.5 : 0})"><rect x="${-w / 2 + 5}" y="${-h / 2 + 6}" width="${w}" height="${h}" rx="8" opacity=".14"/><rect x="${-w / 2}" y="${-h / 2}" width="${w}" height="${h}" rx="8" fill="${dark ? '#111' : '#fff'}" stroke="#000" stroke-width="3"/>${body}<g fill="${dark ? '#fff' : '#000'}" transform="translate(${i.kind === 'notebook' ? 8 : 0} 0)">${lines(i.text, 13, size)}</g></g>`;
  }

  /** For tests: whether every step found its verb, its thing and its place. */
  get problems(): string[] { return [...new Set(this.missing)]; }
}

export const CAST: Record<string, string> = Object.fromEntries(PARTNERS.map(p => [p, esc(p)]));
