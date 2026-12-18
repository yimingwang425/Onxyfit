/**
 * Form check from body landmarks (MediaPipe Pose's 33 points), one frame at a time.
 *
 * Pure and camera-free so it can be tested on synthetic motion. Everything here is a reference
 * for the user, never an input to progression: counting on a phone camera is good, not perfect.
 *
 * How a rep is found: one joint angle per exercise family is turned into progress through the
 * rep (0 at the start position, 1 at the end of the range). A rep starts when progress leaves
 * the start zone (≤ 0.2) and passes 0.4, and ends when it comes back to ≤ 0.2. Reaching 0.8 is a
 * full rep; 0.4 to 0.8 a partial one. The thresholds leave room for noise and for people whose
 * range is a little short, and a pause at the bottom never splits a rep.
 */

export interface Landmark {
  x: number; // 0..1 across the image
  y: number; // 0..1 down the image
  z?: number;
  visibility?: number;
}

export type Family = 'squat' | 'pushup' | 'hinge' | 'press';

/** The exercises the camera can check, by library id. */
export const FORM_CHECK: Record<string, Family> = {
  back_squat: 'squat',
  goblet_squat: 'squat',
  kb_goblet_squat: 'squat',
  bw_squat: 'squat',
  pause_squat: 'squat',
  push_up: 'pushup',
  incline_push_up: 'pushup',
  decline_push_up: 'pushup',
  close_push_up: 'pushup',
  barbell_rdl: 'hinge',
  db_rdl: 'hinge',
  ohp: 'press',
  db_standing_press: 'press',
  db_shoulder_press: 'press',
  machine_shoulder_press: 'press',
};

const STANDING_PRESS = new Set(['ohp', 'db_standing_press']);
/**
 * Timing thresholds, in progress. Movements ease in and out, so the count starts at the last
 * frame within STILL of the start position and the bottom is reached within NEAR of the deepest
 * point: close enough that a 3 s descent reads as about 2.5 s, not 2.
 */
const STILL = 0.03;
const NEAR = 0.02;

/**
 * What drives the rep in each family: a measure taken from one side of the body, its value at the
 * start and at the end of the range, and how far through the range counts as a full rep.
 *
 * The start is only a first guess: people stand and lock out differently, so the analyzer learns
 * it from the most extended position it sees, within `restRange`.
 *
 * Squats use the height of the hips over the knees, in thigh lengths (about 1 standing): "full
 * depth" then means what coaches mean by it, whatever the person's build. A knee angle at parallel
 * ranges from about 50° to 80° with how far the shins lean. Coaches' parallel is the hip crease
 * level with the top of the knee, which leaves the hip joint, the landmark, a quarter of a thigh
 * above the knee joint: so 0.25 is the end of the range, and within 0.4 counts as full depth.
 * Checked against MediaPipe's own landmarks, which put the hip a little high on a deep squat.
 */
interface Spec {
  measure: (a: Record<Part, P>) => number;
  rest: number;
  end: number;
  restRange: [number, number];
  full: number;
}

const SPEC: Record<Family, Spec> = {
  squat: { measure: a => (a.knee[1] - a.hip[1]) / (len(sub(a.hip, a.knee)) || 1), rest: 0.95, end: 0.25, restRange: [0.6, 1.05], full: 0.8 },
  pushup: { measure: a => angle(a.shoulder, a.elbow, a.wrist), rest: 160, end: 80, restRange: [140, 178], full: 0.8 },
  hinge: { measure: a => angle(a.shoulder, a.hip, a.knee), rest: 165, end: 110, restRange: [145, 180], full: 0.8 },
  press: { measure: a => angle(a.shoulder, a.elbow, a.wrist), rest: 90, end: 160, restRange: [70, 110], full: 0.8 },
};

// MediaPipe Pose landmark indices, left side; the right side is one more.
const L = { nose: 0, shoulder: 11, elbow: 13, wrist: 15, hip: 23, knee: 25, ankle: 27, heel: 29, toe: 31 };
type Part = keyof typeof L;

type P = [number, number];

/** One side of the body in pixels (y down), with how sure the model is. */
interface Body {
  side: 'left' | 'right';
  at: Record<Part, P>;
  /** The far side: often a guess, so only used to overrule a fault the near side alone shows. */
  other: Record<Part, P>;
  vis: number;
  /** Shoulder-to-shoulder width over torso length: small when filmed from the side. */
  across: number;
}

export interface FrameState {
  /** The body was found well enough to use. */
  seen: boolean;
  /** Progress through the rep, 0 to 1 (about). */
  progress: number;
  reps: number;
  /** The camera sees the body from the front: ask the user to turn sideways. */
  turnSideways: boolean;
  /** The last finished rep, for live feedback. */
  last: RepResult | null;
}

export type Fault =
  | 'shallow' // squat: hips stay above the knees
  | 'sag' // push-up: hips drop below the line
  | 'pike' // push-up: hips push up
  | 'kneeBend' // RDL: knees bend into a squat
  | 'drift' // RDL: the weight drifts away from the legs
  | 'noLockout' // press: arms not straight overhead
  | 'leanBack'; // standing press: leaning back to press

export interface RepResult {
  index: number;
  /** How far through the range the rep went (1 = the full range). */
  depth: number;
  full: boolean;
  /** Seconds lowering (the eccentric), at the turn, and lifting. */
  eccentric: number;
  pause: number;
  concentric: number;
  faults: Fault[];
}

export interface Finding {
  key: string;
  params: Record<string, string | number>;
  level: 'good' | 'warn';
}

export interface Summary {
  reps: RepResult[];
  full: number;
  partial: number;
  findings: Finding[];
}

const deg = (r: number) => (r * 180) / Math.PI;
const sub = (a: P, b: P): P => [a[0] - b[0], a[1] - b[1]];
const len = (a: P) => Math.hypot(a[0], a[1]);

/** The angle at b between a and c, in degrees. */
export function angle(a: P, b: P, c: P): number {
  const u = sub(a, b);
  const v = sub(c, b);
  const cos = (u[0] * v[0] + u[1] * v[1]) / ((len(u) * len(v)) || 1);
  return deg(Math.acos(Math.max(-1, Math.min(1, cos))));
}

/** Signed distance of p from the line a→b, over |ab|: positive when p is below the line (image y down). */
function offLine(p: P, a: P, b: P): number {
  const d = sub(b, a);
  const l = len(d) || 1;
  const cross = (d[0] * (p[1] - a[1]) - d[1] * (p[0] - a[0])) / l;
  // make "below" positive whichever way the line runs
  return (d[0] >= 0 ? cross : -cross) / l;
}

const median = (xs: number[]) => {
  const s = [...xs].sort((a, b) => a - b);
  return s.length ? (s.length % 2 ? s[(s.length - 1) / 2] : (s[s.length / 2 - 1] + s[s.length / 2]) / 2) : 0;
};
const round1 = (x: number) => Math.round(x * 10) / 10;

export class FormAnalyzer {
  readonly family: Family;
  private readonly spec: (typeof SPEC)[Family];
  private readonly standingPress: boolean;

  private side: 'left' | 'right' | null = null;
  private smooth: number | null = null;
  /** The start position's value, learned from what the user does. */
  private restValue: number;
  private lastT: number | null = null;
  /** Recent lengths of the segment that should not change through the rep (see `span`). */
  private spans: number[] = [];

  private moving = false;
  /** Last time at the start position (progress ≤ 0.2), and truly still there (≤ 0.05). */
  private restT = 0;
  private stillT = 0;
  /** The rep just counted, whose lift (or lowering) is timed until the body is back at rest. */
  private tail: { rep: RepResult; leave: number; until: number } | null = null;
  private samples: { t: number; p: number; b: Body }[] = [];
  private progress = 0;
  private turnVotes = 0;
  readonly reps: RepResult[] = [];

  /**
   * @param exercise library id (see FORM_CHECK)
   * @param aspect the video's width over its height, to measure angles in true proportions
   * @param tempo the guide's seconds down, paused and up, to compare the lowering against
   */
  constructor(
    readonly exercise: string,
    private readonly aspect: number,
    private readonly tempo: [number, number, number] | null = null,
  ) {
    const family = FORM_CHECK[exercise];
    if (!family) throw new Error(`no form check for ${exercise}`);
    this.family = family;
    this.spec = SPEC[family];
    this.standingPress = STANDING_PRESS.has(exercise);
    this.restValue = this.firstRest();
  }

  /** The least extended start the analyzer accepts, so anything more extended replaces it. */
  private firstRest(): number {
    return this.direction > 0 ? this.spec.restRange[1] : this.spec.restRange[0];
  }

  /** +1 when the measure grows through the rep (press), -1 when it shrinks (squat). */
  private get direction(): number {
    return Math.sign(this.spec.end - this.spec.rest);
  }

  /** Feed one frame; `t` in seconds. Landmarks may be missing when nobody is in view. */
  push(t: number, landmarks: Landmark[] | null | undefined): FrameState {
    const found = landmarks && landmarks.length >= 33 ? this.body(landmarks) : null;
    // a frame where the model has lost the shape of the body counts as no frame
    const body = found && this.plausible(found) ? found : null;
    // a long gap (out of frame, put the phone down) starts over rather than inventing a rep
    if (!body) {
      if (this.lastT != null && t - this.lastT > 1.2) this.reset();
      return this.state(false);
    }
    if (this.lastT != null && t - this.lastT > 1.2) this.reset();
    const dt = this.lastT == null ? 0 : t - this.lastT;
    this.lastT = t;

    this.turnVotes = Math.max(-20, Math.min(20, this.turnVotes + (body.across > 0.55 ? 1 : -1)));

    const raw = this.spec.measure(body.at);
    const alpha = this.smooth == null ? 1 : 1 - Math.exp(-dt / 0.07);
    this.smooth = this.smooth == null ? raw : this.smooth + alpha * (raw - this.smooth);
    const { end, restRange } = this.spec;
    // the start position: the most extended value seen, kept within reason
    this.restValue =
      this.direction > 0 ? Math.max(restRange[0], Math.min(this.restValue, this.smooth)) : Math.min(restRange[1], Math.max(this.restValue, this.smooth));
    const p = (this.smooth - this.restValue) / (end - this.restValue);
    this.progress = p;

    if (this.tail && (p <= STILL || p >= 0.4 || t > this.tail.until)) this.closeTail(p <= STILL ? t : this.restT);
    if (!this.moving) {
      if (p <= 0.2) this.restT = t;
      if (p <= STILL) this.stillT = t;
      if (p >= 0.4) {
        this.moving = true;
        // timed from when the body really started moving, if that was just before
        const start = this.restT - this.stillT < 2 ? this.stillT : this.restT;
        this.samples = [{ t: start, p: STILL, b: body }];
      }
    }
    if (this.moving) {
      this.samples.push({ t, p, b: body });
      if (p <= 0.2) {
        this.finishRep(t);
        this.moving = false;
        this.restT = t;
        this.stillT = t;
      }
      // a rep that never comes back (sat down, walked off) is dropped
      else if (t - this.samples[0].t > 20) this.moving = false;
    }
    return this.state(true);
  }

  summary(): Summary {
    if (this.tail) this.closeTail(this.restT);
    return summarize(this.reps, this.tempo);
  }

  private state(seen: boolean): FrameState {
    return {
      seen,
      progress: Math.max(0, Math.min(1, this.progress)),
      reps: this.reps.length,
      turnSideways: this.turnVotes > 8,
      last: this.reps[this.reps.length - 1] ?? null,
    };
  }

  private reset() {
    if (this.tail) this.closeTail(this.restT);
    this.moving = false;
    this.restValue = this.firstRest();
    this.smooth = null;
    this.samples = [];
    this.lastT = null;
  }

  /**
   * A length that stays the same through the whole rep when seen from the side: the shin in a
   * squat, the torso in a hinge, shoulder to ankle in a push-up, the arm in a press. Not the thigh: on a deep
   * squat the model draws the hip closer to the knee, and the thigh looks half as long.
   */
  private span(a: Record<Part, P>): number {
    switch (this.family) {
      case 'pushup':
        return len(sub(a.shoulder, a.ankle));
      case 'press':
        return len(sub(a.shoulder, a.elbow)) + len(sub(a.elbow, a.wrist));
      case 'hinge':
        // the bar hides the shins at the bottom of a deadlift
        return len(sub(a.shoulder, a.hip));
      default:
        return len(sub(a.knee, a.ankle));
    }
  }

  /**
   * The model sometimes loses the body for a few frames (lying flat, arms across the torso) and
   * draws a different person: a push-up whose feet jump to the hands. Such frames change the
   * length in `span` far more than any real movement does, so they are left out.
   */
  private plausible(b: Body): boolean {
    const v = this.span(b.at);
    if (this.spans.length >= 8) {
      const sorted = [...this.spans].sort((x, y) => x - y);
      const typical = sorted[sorted.length >> 1];
      if (v < 0.65 * typical || v > 1.5 * typical) return false;
    }
    this.spans.push(v);
    if (this.spans.length > 90) this.spans.shift();
    return true;
  }

  /** The side facing the camera, kept unless the other becomes clearly better. */
  private body(lm: Landmark[]): Body | null {
    const need: Part[] = this.family === 'squat' || this.family === 'hinge' ? ['shoulder', 'hip', 'knee', 'ankle'] : ['shoulder', 'elbow', 'wrist', 'hip'];
    if (this.family === 'pushup') need.push('ankle');
    if (this.family === 'hinge') need.push('wrist');
    const sideVis = (s: 0 | 1) => need.reduce((sum, k) => sum + (lm[L[k] + s].visibility ?? 1), 0) / need.length;
    // From the side, the far leg is often a guess, and a confident one: sometimes drawn bending
    // backwards. Knees never sit well behind the hips in a squat or a hinge, so a leg drawn that
    // way loses to the other. Which way is forward: the nose is ahead of the shoulders.
    const legs = this.family === 'squat' || this.family === 'hinge';
    const facing = Math.sign(lm[L.nose].x - (lm[L.shoulder].x + lm[L.shoulder + 1].x) / 2) || 1;
    const torsoLen = Math.hypot((lm[L.shoulder].x - lm[L.hip].x) * this.aspect, lm[L.shoulder].y - lm[L.hip].y) || 1;
    const backwards = (s: 0 | 1) => legs && ((lm[L.knee + s].x - lm[L.hip + s].x) * this.aspect * facing) / torsoLen < -0.12;
    const score = (s: 0 | 1) => sideVis(s) - (backwards(s) ? 0.5 : 0);
    const left = score(0);
    const right = score(1);
    if (this.side == null) this.side = left >= right ? 'left' : 'right';
    else if (this.side === 'left' && right > left + 0.15) this.side = 'right';
    else if (this.side === 'right' && left > right + 0.15) this.side = 'left';
    const vis = sideVis(this.side === 'left' ? 0 : 1);
    if (vis < 0.5) return null;
    // the model goes on guessing joints past the edge of the picture: too close to the camera,
    // with the feet or hands cut off, there is nothing to measure
    const inside = (l: Landmark) => l.x > -0.01 && l.x < 1.01 && l.y > -0.01 && l.y < 1.01;
    const edge: Part[] = [...need, 'nose', ...(legs ? (['heel', 'toe'] as Part[]) : [])];
    if (!edge.every(k => inside(lm[k === 'nose' ? L.nose : L[k] + (this.side === 'left' ? 0 : 1)]))) return null;
    const s = this.side === 'left' ? 0 : 1;
    const px = (l: Landmark): P => [l.x * this.aspect, l.y];
    const points = (side: number) => {
      const out = {} as Record<Part, P>;
      (Object.keys(L) as Part[]).forEach(k => (out[k] = px(lm[k === 'nose' ? L.nose : L[k] + side])));
      return out;
    };
    const at = points(s);
    const other = points(1 - s);
    const torso = len(sub(at.shoulder, at.hip)) || 1;
    const across = len(sub(px(lm[L.shoulder]), px(lm[L.shoulder + 1]))) / torso;
    return { side: this.side, at, other, vis, across };
  }

  private finishRep(endT: number) {
    const s = this.samples;
    const maxP = Math.max(...s.map(x => x.p));
    // nobody does a rep in under 0.6 s: a flicker of bad frames, not a rep
    if (maxP < 0.4 || s[s.length - 1].t - s[0].t < 0.6) return;
    const near = s.filter(x => x.p >= maxP - NEAR);
    const reach = near[0].t;
    const leave = near[near.length - 1].t;
    const startT = s[0].t;
    // the frames at the end of the range, where most of the checks look: several, so that one
    // badly drawn frame cannot make (or hide) a fault
    const bottom = s.filter(x => x.p >= maxP - 0.1).map(x => x.b);
    const full = maxP >= this.spec.full;
    const faults = this.faults(bottom, s.map(x => x.b));
    // a squat that stops above parallel is the one thing to fix about it
    if (this.family === 'squat' && !full) faults.unshift('shallow');
    // for a press the lowering comes second; for the rest it comes first
    const first = reach - startT;
    const r: RepResult = { index: this.reps.length, depth: Math.round(maxP * 100) / 100, full, eccentric: 0, pause: round1(leave - reach), concentric: 0, faults };
    this.reps.push(r);
    this.setTimes(r, first, endT - leave);
    this.tail = { rep: r, leave, until: endT + 1.5 };
  }

  /** The second half of the last rep ends when the body is back at rest. */
  private closeTail(endT: number) {
    const tail = this.tail!;
    this.tail = null;
    const first = this.family === 'press' ? tail.rep.concentric : tail.rep.eccentric;
    this.setTimes(tail.rep, first, Math.max(endT - tail.leave, this.family === 'press' ? tail.rep.eccentric : tail.rep.concentric));
  }

  /** For a press the lowering comes second; for the rest it comes first. */
  private setTimes(r: RepResult, first: number, second: number) {
    r.eccentric = round1(this.family === 'press' ? second : first);
    r.concentric = round1(this.family === 'press' ? first : second);
  }

  private faults(end: Body[], all: Body[]): Fault[] {
    const out: Fault[] = [];
    /** The typical value of a reading over the end-of-range frames. */
    const at = (f: (a: Record<Part, P>) => number) => median(end.map(b => f(b.at)));
    /**
     * The same, read from both legs and taking the better: in a hinge the bar hides the legs and
     * the model guesses, and a fault both legs do not show is more likely the guess than the lift.
     */
    const better = (f: (a: Record<Part, P>) => number, best: (x: number, y: number) => number) =>
      median(end.map(b => best(f(b.at), f(b.other))));
    switch (this.family) {
      case 'pushup': {
        const lines = all.map(b => offLine(b.at.hip, b.at.shoulder, b.at.ankle));
        // the worst moment over the rep, ignoring a single noisy frame
        const sorted = [...lines].sort((x, y) => x - y);
        const low = sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * 0.9))];
        const high = sorted[Math.floor(sorted.length * 0.1)];
        if (low > 0.07) out.push('sag');
        else if (high < -0.1) out.push('pike');
        break;
      }
      case 'hinge': {
        if (better(a => angle(a.hip, a.knee, a.ankle), Math.max) < 135) out.push('kneeBend');
        const drift = better(a => Math.abs(a.wrist[0] - (a.heel[0] + a.toe[0]) / 2) / (len(sub(a.hip, a.knee)) + len(sub(a.knee, a.ankle)) || 1), Math.min);
        if (drift > 0.3) out.push('drift');
        break;
      }
      case 'press': {
        if (at(a => angle(a.shoulder, a.elbow, a.wrist)) < 155) out.push('noLockout');
        if (this.standingPress) {
          const lean = at(a => deg(Math.atan2((a.shoulder[0] - a.hip[0]) * (Math.sign(a.nose[0] - a.shoulder[0]) || 1), a.hip[1] - a.shoulder[1])));
          if (lean < -14) out.push('leanBack');
        }
        break;
      }
    }
    return out;
  }
}

/** What to tell the user about a set: counts, then what went well or what to fix, most common first. */
export function summarize(reps: RepResult[], tempo: [number, number, number] | null = null): Summary {
  const full = reps.filter(r => r.full).length;
  const partial = reps.length - full;
  const findings: Finding[] = [];
  if (!reps.length) return { reps, full, partial, findings: [{ key: 'none', params: {}, level: 'warn' }] };

  // short reps that already say why (a squat above parallel) are not counted twice
  const unexplained = reps.filter(r => !r.full && !r.faults.includes('shallow')).length;
  if (unexplained) findings.push({ key: 'partial', params: { n: unexplained, total: reps.length }, level: 'warn' });

  const counts = new Map<Fault, number>();
  reps.forEach(r => r.faults.forEach(f => counts.set(f, (counts.get(f) ?? 0) + 1)));
  [...counts.entries()]
    .sort((x, y) => y[1] - x[1])
    .forEach(([f, n]) => findings.push({ key: f, params: { n, total: reps.length }, level: 'warn' }));

  // range: did the reps go to the same place?
  const depths = reps.filter(r => r.full).map(r => r.depth);
  if (depths.length >= 3) {
    const mean = depths.reduce((s, x) => s + x, 0) / depths.length;
    const sd = Math.sqrt(depths.reduce((s, x) => s + (x - mean) ** 2, 0) / depths.length);
    if (sd > 0.12) findings.push({ key: 'uneven', params: {}, level: 'warn' });
  }

  // lowering speed against the guide's tempo
  const ecc = median(reps.map(r => r.eccentric));
  const goal = tempo?.[0] ?? null;
  if (goal != null && goal >= 2 && ecc < goal * 0.6) findings.push({ key: 'fast', params: { s: round1(ecc), goal }, level: 'warn' });
  else if (reps.length >= 2) findings.push({ key: 'tempo', params: { s: round1(ecc) }, level: 'good' });

  if (!counts.size && !partial) findings.unshift({ key: 'clean', params: { n: reps.length }, level: 'good' });
  return { reps, full, partial, findings };
}
