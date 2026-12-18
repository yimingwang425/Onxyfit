import { DEMOS } from '../demo/demos';
import { Demo, Figure, Pose, figure, frameAt, mixPose } from '../demo/rig';
import { FormAnalyzer, Landmark, summarize } from './pose-analysis';
import { ASPECT as REC_ASPECT, BARBELL_RDL, INDICES, PUSH_UP, SQUAT } from './recordings';

/**
 * Motion for the tests comes from the app's own demo figures (real joint geometry, real tempo),
 * turned into the 33 landmarks MediaPipe gives: the near side is the left, seen clearly; the far
 * side is the right, less sure, as on a real side-on video.
 */
const ASPECT = 9 / 16; // a phone held upright

function landmarks(f: Figure, rng?: () => number): Landmark[] {
  const k = 0.42; // body height in image heights
  const cx = (f.hip[0] - 0.05) * k;
  const out: Landmark[] = Array.from({ length: 33 }, () => ({ x: 0.5, y: 0.5, visibility: 0.1 }));
  const jitter = () => (rng ? (rng() - 0.5) * 0.008 : 0);
  const put = (i: number, p: [number, number], vis: number) => {
    out[i] = { x: 0.5 + (p[0] * k - cx) / ASPECT + jitter(), y: 0.88 - p[1] * k + jitter(), visibility: vis };
  };
  put(0, [f.head[0] + 0.05, f.head[1]], 0.99);
  ([['near', 0, 0.98], ['far', 1, 0.72]] as const).forEach(([which, s, vis]) => {
    const side = f[which];
    put(11 + s, side.shoulder, vis);
    put(13 + s, side.elbow, vis);
    put(15 + s, side.hand, vis);
    put(23 + s, side.hip, vis);
    put(25 + s, side.knee, vis);
    put(27 + s, side.ankle, vis);
    put(29 + s, side.heel, vis);
    put(31 + s, side.toe, vis);
  });
  return out;
}

/** A little deterministic noise. */
function seeded(seed: number) {
  let x = seed;
  return () => ((x = (x * 16807) % 2147483647) / 2147483647);
}

interface Run {
  exercise: string;
  demo: Demo;
  tempo: [number, number, number] | null;
  reps: number;
  noise?: boolean;
  drop?: number;
  view?: 'side' | 'front';
  /** Change the landmarks of a frame, as a real model might get them wrong. */
  tweak?: (lm: Landmark[], t: number) => Landmark[];
}

function run(r: Run) {
  const a = new FormAnalyzer(r.exercise, ASPECT, r.tempo);
  const rng = seeded(7);
  const cycle = cycleSeconds(r.demo, r.tempo);
  const end = cycle * r.reps + 0.6;
  let state = a.push(0, landmarks(figure(r.demo.rest, r.view ?? r.demo.view ?? 'side')));
  for (let t = 1 / 30; t < end; t += 1 / 30) {
    if (r.drop && rng() < r.drop) {
      state = a.push(t, null);
      continue;
    }
    const f = frameAt(r.demo, r.tempo, t);
    const lm = landmarks(figure(f.pose, r.view ?? r.demo.view ?? 'side'), r.noise ? rng : undefined);
    state = a.push(t, r.tweak ? r.tweak(lm, t) : lm);
  }
  return { state, summary: a.summary() };
}

function cycleSeconds(d: Demo, tempo: [number, number, number] | null): number {
  // the loop length: find where the rep counter of frameAt ticks over
  for (let t = 0.5; t < 30; t += 0.01) if (frameAt(d, tempo, t).rep === 1) return t;
  return 5;
}

/** Play back a recording of real MediaPipe output (see recordings.ts). */
function replay(exercise: string, rows: number[][], tempo: [number, number, number]) {
  const a = new FormAnalyzer(exercise, REC_ASPECT, tempo);
  for (const row of rows) {
    if (row.length === 1) {
      a.push(row[0], null);
      continue;
    }
    const lm: Landmark[] = Array.from({ length: 33 }, () => ({ x: 0.5, y: 0.5, visibility: 0 }));
    INDICES.forEach((i, k) => (lm[i] = { x: row[1 + 3 * k], y: row[2 + 3 * k], visibility: row[3 + 3 * k] }));
    a.push(row[0], lm);
  }
  return a.summary();
}

/** The same exercise with its end position only part of the way there. */
const short = (d: Demo, amount: number): Demo => ({ ...d, work: mixPose(d.rest, d.work, amount) });

/** Push-up poses with the hips dropped (dy < 0) or raised, hands, feet and shoulders where they were. */
const shiftHips = (d: Demo, dy: number): Demo => {
  const move = (p: Pose): Pose => {
    const shoulder = figure(p).neck;
    const hip: [number, number] = [p.hip[0], p.hip[1] + dy];
    const torso = (Math.atan2(shoulder[0] - hip[0], shoulder[1] - hip[1]) * 180) / Math.PI;
    return { ...p, hip, torso };
  };
  return { ...d, rest: move(d.rest), work: move(d.work) };
};

describe('form check analysis', () => {
  it('counts squats to the guide tempo and finds nothing wrong with good ones', () => {
    const { summary } = run({ exercise: 'bw_squat', demo: DEMOS['bw_squat'], tempo: [3, 1, 1], reps: 5 });
    expect(summary.reps.length).toBe(5);
    expect(summary.full).toBe(5);
    summary.reps.forEach(r => expect(r.faults).toEqual([]));
    // the demo lowers for 3 s and stands up for 1 s, easing in and out at both ends; the
    // slow edges look like standing still, as they would to a coach counting along
    summary.reps.forEach(r => expect(r.eccentric).toBeGreaterThanOrEqual(2.3));
    summary.reps.forEach(r => expect(r.eccentric).toBeLessThan(3.6));
    summary.reps.forEach(r => expect(r.concentric).toBeLessThan(1.6));
    expect(summary.findings[0].key).toBe('clean');
  });

  it('does not split a rep on a pause at the bottom', () => {
    const { summary } = run({ exercise: 'pause_squat', demo: DEMOS['pause_squat'], tempo: [3, 2, 1], reps: 4 });
    expect(summary.reps.length).toBe(4);
    summary.reps.forEach(r => expect(r.pause).toBeGreaterThan(1.2));
  });

  it('calls out half squats as partial and above parallel', () => {
    const { summary } = run({ exercise: 'goblet_squat', demo: short(DEMOS['goblet_squat'], 0.55), tempo: [3, 1, 1], reps: 4 });
    expect(summary.reps.length).toBe(4);
    expect(summary.full).toBe(0);
    expect(summary.findings[0]).toEqual({ key: 'shallow', params: { n: 4, total: 4 }, level: 'warn' });
  });

  it('ignores movements too small to be reps', () => {
    const { summary } = run({ exercise: 'bw_squat', demo: short(DEMOS['bw_squat'], 0.08), tempo: [3, 1, 1], reps: 4 });
    expect(summary.reps.length).toBe(0);
    expect(summary.findings[0].key).toBe('none');
  });

  it('keeps counting through jitter and dropped frames', () => {
    const { summary } = run({ exercise: 'back_squat', demo: DEMOS['back_squat'], tempo: [3, 1, 1], reps: 6, noise: true, drop: 0.1 });
    expect(summary.reps.length).toBe(6);
    expect(summary.full).toBe(6);
    // jitter makes the start and bottom harder to pin down, but the tempo still reads about right
    summary.reps.forEach(r => expect(r.eccentric).toBeGreaterThan(1.9));
    summary.reps.forEach(r => expect(r.eccentric).toBeLessThan(3.6));
    expect(summary.findings.some(f => f.key === 'fast')).toBe(false);
  });

  it('checks push-ups for range and a straight body', () => {
    const good = run({ exercise: 'push_up', demo: DEMOS['push_up'], tempo: [2, 0, 1], reps: 5 }).summary;
    expect(good.reps.length).toBe(5);
    expect(good.full).toBe(5);
    good.reps.forEach(r => expect(r.faults).toEqual([]));

    const sag = run({ exercise: 'push_up', demo: shiftHips(DEMOS['push_up'], -0.08), tempo: [2, 0, 1], reps: 4 }).summary;
    expect(sag.reps.length).toBe(4);
    expect(sag.findings.map(f => f.key)).toContain('sag');
  });

  it('tells a hinge from a squat', () => {
    const rdl = run({ exercise: 'barbell_rdl', demo: DEMOS['barbell_rdl'], tempo: [3, 0, 1], reps: 4 }).summary;
    expect(rdl.reps.length).toBe(4);
    rdl.reps.forEach(r => expect(r.faults).toEqual([]));

    const squatted = run({ exercise: 'barbell_rdl', demo: DEMOS['goblet_squat'], tempo: [3, 0, 1], reps: 3 }).summary;
    expect(squatted.findings.map(f => f.key)).toContain('kneeBend');
  });

  it('checks the press for lockout, counting the lowering as the eccentric', () => {
    const press = run({ exercise: 'ohp', demo: DEMOS['ohp'], tempo: [2, 0, 1], reps: 4 }).summary;
    expect(press.reps.length).toBe(4);
    press.reps.forEach(r => expect(r.faults).toEqual([]));
    press.reps.forEach(r => expect(r.eccentric).toBeGreaterThan(r.concentric));

    const half = run({ exercise: 'ohp', demo: short(DEMOS['ohp'], 0.7), tempo: [2, 0, 1], reps: 3 }).summary;
    expect(half.findings.map(f => f.key)).toContain('noLockout');
  });

  it('asks to turn sideways when filmed from the front', () => {
    const front = run({ exercise: 'bw_squat', demo: DEMOS['db_lateral_raise'], tempo: [2, 0, 1], reps: 1, view: 'front' });
    expect(front.state.turnSideways).toBeTrue();
    const side = run({ exercise: 'bw_squat', demo: DEMOS['bw_squat'], tempo: [2, 0, 1], reps: 1 });
    expect(side.state.turnSideways).toBeFalse();
  });

  it('starts over after a long gap instead of inventing a rep', () => {
    const a = new FormAnalyzer('bw_squat', ASPECT);
    const d = DEMOS['bw_squat'];
    a.push(0, landmarks(figure(d.rest)));
    a.push(0.5, landmarks(figure(mixPose(d.rest, d.work, 0.9))));
    a.push(3, null);
    a.push(3.1, landmarks(figure(d.rest)));
    expect(a.reps.length).toBe(0);
  });

  it('ignores a far leg the model draws bending backwards', () => {
    // seen from the side, the hidden leg is a guess, sometimes a confident and wrong one
    const { summary } = run({
      exercise: 'back_squat', demo: DEMOS['back_squat'], tempo: [3, 1, 1], reps: 4,
      tweak: lm => {
        const hip = lm[24], knee = lm[26];
        lm[26] = { x: hip.x - (knee.x - hip.x), y: knee.y, visibility: 0.99 };
        [24, 26, 28, 12].forEach(i => (lm[i] = { ...lm[i], visibility: 0.99 }));
        return lm;
      },
    });
    expect(summary.reps.length).toBe(4);
    expect(summary.full).toBe(4);
  });

  it('leaves out frames where the model has lost the shape of the body', () => {
    // at the bottom of a push-up, a few frames with the feet drawn next to the hands
    const { summary } = run({
      exercise: 'push_up', demo: DEMOS['push_up'], tempo: [2, 0, 1], reps: 5,
      tweak: (lm, t) => {
        if (t % 3 > 1.6 && t % 3 < 2.2) [27, 28, 29, 30, 31, 32].forEach(i => (lm[i] = { ...lm[i], x: lm[15].x - 0.05, y: lm[15].y }));
        return lm;
      },
    });
    expect(summary.reps.length).toBe(5);
  });

  it('counts nothing while the feet are out of the picture', () => {
    // too close to the camera: the model still draws the ankles, below the bottom edge
    const { summary, state } = run({
      exercise: 'bw_squat', demo: DEMOS['bw_squat'], tempo: [2, 0, 1], reps: 3,
      tweak: lm => lm.map(l => ({ ...l, y: (l.y - 0.5) * 2.2 + 0.5 })),
    });
    expect(summary.reps.length).toBe(0);
    expect(state.seen).toBeFalse();
  });

  describe('on real MediaPipe output', () => {
    it('counts recorded squats, each as deep as it was', () => {
      const s = replay('back_squat', SQUAT, [3, 1, 1]);
      expect(s.reps.length).toBe(5);
      // the recording starts part of the way into the first rep
      expect(s.reps.slice(1).every(r => r.full && !r.faults.length)).toBeTrue();
      expect(s.findings.some(f => f.key === 'fast')).toBeFalse();
    });

    it('counts recorded RDLs without blaming the knees the bar hides', () => {
      const s = replay('barbell_rdl', BARBELL_RDL, [3, 1, 1]);
      expect(s.reps.length).toBe(5);
      expect(s.reps.slice(1).every(r => r.full && !r.faults.length)).toBeTrue();
    });

    it('does not invent push-ups when the model cannot read the bottom', () => {
      // a flat silhouette with the arms against the body: the model loses it at the bottom of
      // every rep; better to count too few than to count the flicker
      const s = replay('push_up', PUSH_UP, [3, 1, 1]);
      expect(s.reps.length).toBeLessThanOrEqual(5);
    });
  });

  it('flags lowering much faster than the guide tempo', () => {
    const reps = [0, 1, 2].map(i => ({ index: i, depth: 1, full: true, eccentric: 0.8, pause: 0, concentric: 0.8, faults: [] }));
    const s = summarize(reps, [3, 1, 1]);
    expect(s.findings.find(f => f.key === 'fast')?.params).toEqual({ s: 0.8, goal: 3 });
  });
});
