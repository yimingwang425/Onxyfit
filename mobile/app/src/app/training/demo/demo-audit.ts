import { DEMOS } from './demos';
import { add, anchor, BODY, centerOfMassX, Demo, Figure, figure, len, Limb, midfoot, mixPose, point, Pose, sub, swapSides, targetOf, Vec } from './rig';

/**
 * Checks that the demos move like the lifts they show, so a mistake in a keyframe is caught by a
 * test rather than taught to a user. General rules hold for every exercise (limbs reach what they
 * hold, nothing goes through the floor, planted feet stay flat, knees and elbows bend the right
 * way); the coaching rules hold for the families that have them (squat depth, bar over mid-foot,
 * a straight body in a push-up, a still elbow in a curl...).
 */

const deg = (r: number) => (r * 180) / Math.PI;

/** The inside angle at b, in degrees (180 = straight). */
export function angleAt(a: Vec, b: Vec, c: Vec): number {
  const u = sub(a, b);
  const v = sub(c, b);
  return deg(Math.acos(Math.max(-1, Math.min(1, (u[0] * v[0] + u[1] * v[1]) / (len(u) * len(v) || 1)))));
}

/** How far p is from the line through a and b. */
export function offLine(p: Vec, a: Vec, b: Vec): number {
  const d = sub(b, a);
  return Math.abs(d[0] * (a[1] - p[1]) - d[1] * (a[0] - p[0])) / (len(d) || 1);
}

/** Sine of the turn from the first segment to the second: < 0 when a knee flexes, > 0 when an elbow does. */
function turn(a: Vec, b: Vec, c: Vec): number {
  const u = sub(b, a);
  const v = sub(c, b);
  return (u[0] * v[1] - u[1] * v[0]) / (len(u) * len(v) || 1);
}

function loadMass(d: Demo): number {
  return d.gear?.some(g => g.k === 'plate') ? 0.6 : d.gear?.some(g => g.k === 'db' || g.k === 'kb') ? 0.2 : 0;
}

export function audit(id: string, d: Demo): string[] {
  const problems: string[] = [];
  const view = d.view ?? 'side';
  const fail = (what: string) => problems.push(`${id}: ${what}`);
  const poses: [string, Pose][] = [];
  for (const t of [0, 0.25, 0.5, 0.75, 1]) {
    const p = mixPose(d.rest, d.work, t);
    poses.push([`t=${t}`, p]);
    if (d.alt) poses.push([`t=${t} other side`, swapSides(p)]);
  }

  for (const [when, pose] of poses) {
    const f = figure(pose, view);
    // limbs reach what they hold
    const check = (l: Limb, root: Vec, l1: number, l2: number, what: string) => {
      const target = targetOf(l, pose, f.neck);
      if (target && !l.straight && !l.hang && len(sub(target, root)) > l1 + l2 + 0.012) {
        fail(`${when}: the ${what} cannot reach its target (${(len(sub(target, root)) - l1 - l2).toFixed(3)} short)`);
      }
    };
    if (view === 'side') {
      check(pose.arms.near, f.near.shoulder, BODY.upperArm, BODY.forearm, 'arm');
      check(pose.legs.near, f.hip, BODY.thigh, BODY.shin, 'leg');
      if (pose.legs.far) check(pose.legs.far, f.hip, BODY.thigh, BODY.shin, 'back leg');
      if (pose.arms.far) check(pose.arms.far, f.far.shoulder, BODY.upperArm, BODY.forearm, 'other arm');
    }
    // nothing below the floor
    for (const s of [f.near, f.far]) {
      for (const [name, p] of Object.entries(s) as [string, Vec][]) {
        if (p[1] < -0.012) fail(`${when}: ${name} is ${(-p[1]).toFixed(3)} below the floor`);
      }
    }
    if (f.head[1] - BODY.headR < -0.01) fail(`${when}: the head is below the floor`);
    // feet planted on the floor stay flat
    if (view === 'side' && !pose.heel) {
      for (const [s, l] of [[f.near, pose.legs.near], [f.far, pose.legs.far ?? pose.legs.near]] as const) {
        if (l.to && !l.rel && l.foot == null && l.to[1] <= 0.05 && (Math.abs(s.heel[1]) > 0.012 || Math.abs(s.toe[1]) > 0.012)) {
          fail(`${when}: a planted foot is not flat`);
        }
      }
    }
    // knees and elbows bend the way they can
    if (view === 'side') {
      const sides = [
        [f.near, pose.legs.near, pose.arms.near],
        [f.far, pose.legs.far ?? pose.legs.near, pose.arms.far ?? pose.arms.near],
      ] as const;
      for (const [s, leg, arm] of sides) {
        if (!leg.outOfPlane && turn(s.hip, s.knee, s.ankle) > Math.sin((12 * Math.PI) / 180)) fail(`${when}: a knee bends the wrong way`);
        if (!arm.outOfPlane && turn(s.shoulder, s.elbow, s.hand) < -Math.sin((12 * Math.PI) / 180) && angleAt(s.shoulder, s.elbow, s.hand) < 170) fail(`${when}: an elbow bends the wrong way`);
      }
    }
  }

  // ---------------------------------------------------------------- the coaching rules
  const rest = figure(d.rest, view);
  const work = figure(d.work, view);
  const mid = figure(mixPose(d.rest, d.work, 0.5), view);
  const load = (f: Figure) => (d.gear?.some(g => g.k === 'plate' || g.k === 'db' || g.k === 'kb') ? { at: point(f, 'load', d.gear), mass: loadMass(d) } : undefined);
  const balanced = (f: Figure, tol: number, when: string) => {
    const off = centerOfMassX(f, load(f)) - midfoot(f);
    if (Math.abs(off) > tol) fail(`${when}: off balance by ${off.toFixed(3)} (body and load not over the feet)`);
  };
  const near = (a: number, b: number, tol: number, what: string) => {
    if (Math.abs(a - b) > tol) fail(`${what} (${(a - b).toFixed(3)})`);
  };

  if (['back_squat', 'goblet_squat', 'kb_goblet_squat', 'bw_squat', 'pause_squat'].includes(id)) {
    if (work.hip[1] > work.near.knee[1] + 0.012) fail(`the bottom is above parallel (hip ${(work.hip[1] - work.near.knee[1]).toFixed(3)} above the knee)`);
    const shin = angleAt(work.near.knee, work.near.ankle, add(work.near.ankle, [0, 1]));
    if (shin > 48) fail(`the shins lean ${shin.toFixed(0)}° at the bottom (more than 48°)`);
    balanced(rest, 0.02, 'top');
    balanced(work, 0.02, 'bottom');
    balanced(mid, 0.05, 'halfway');
    if (id === 'back_squat') {
      near(anchor(rest, 'back')[0], midfoot(rest), 0.04, 'at the top the bar is not over mid-foot');
      near(anchor(work, 'back')[0], midfoot(work), 0.04, 'at the bottom the bar is not over mid-foot');
    }
  }
  if (id === 'deadlift') {
    near(rest.near.hand[0], midfoot(rest), 0.025, 'at the start the bar is not over mid-foot');
    const lift = rest.near.shoulder[0] - rest.near.hand[0];
    if (lift < -0.01 || lift > 0.09) fail(`at the start the shoulders are not just in front of the bar (${lift.toFixed(3)})`);
    if (len(sub(rest.near.hand, rest.near.shoulder)) < BODY.upperArm + BODY.forearm - 0.02) fail('at the start the arms are bent');
    near(rest.near.hand[1] - 0.125, 0, 0.015, 'at the start the plates are not on the floor');
    if (Math.abs(work.torso) > 8) fail('at the top the torso is not upright');
  }
  if (id === 'barbell_rdl' || id === 'db_rdl') {
    if (work.torso < 65) fail(`at the bottom the torso is only ${work.torso.toFixed(0)}° forward`);
    if (angleAt(work.hip, work.near.knee, work.near.ankle) < 150) fail('at the bottom the knees bend too much: that is a squat, not a hinge');
    for (const t of [0.25, 0.5, 0.75]) {
      const f = figure(mixPose(d.rest, d.work, t), view);
      const knee = angleAt(f.hip, f.near.knee, f.near.ankle);
      if (knee < 145) fail(`t=${t}: the knees bend to ${knee.toFixed(0)}° on the way down`);
    }
    near(work.near.hand[0], midfoot(work), 0.04, 'at the bottom the weight drifts away from mid-foot');
    near(work.near.shoulder[0], work.near.hand[0], 0.06, 'at the bottom the arms do not hang straight down');
  }
  if (['push_up', 'incline_push_up', 'decline_push_up', 'close_push_up', 'plank', 'doorframe_row'].includes(id)) {
    for (const [when, f] of [['top', rest], ['bottom', work], ['halfway', mid]] as const) {
      const off = offLine(f.hip, f.near.ankle, f.near.shoulder);
      if (off > 0.015) fail(`${when}: the hips are ${off.toFixed(3)} out of line with the heels and shoulders`);
    }
    if (id.includes('push_up')) {
      // at the bottom the hands sit under the chest; at the top the arms point between straight down and square to the body
      near(work.near.shoulder[0] - 0.02, work.near.hand[0], 0.05, 'at the bottom the hands are not under the chest');
      const arm = (Math.atan2(rest.near.hand[0] - rest.near.shoulder[0], rest.near.shoulder[1] - rest.near.hand[1]) * 180) / Math.PI;
      const square = 90 - rest.torso;
      if (arm < Math.min(0, square) - 5 || arm > Math.max(0, square) + 5) fail(`at the top the arms lean ${arm.toFixed(0)}°`);
      if (angleAt(rest.near.shoulder, rest.near.elbow, rest.near.hand) < 165) fail('at the top the arms are not straight');
      if (angleAt(work.near.shoulder, work.near.elbow, work.near.hand) > 115) fail('at the bottom the elbows hardly bend');
    }
  }
  if (id === 'bench_press' || id === 'db_bench_press') {
    near(rest.near.hand[0], rest.near.shoulder[0], 0.05, 'at the top the weight is not over the shoulders');
    if (angleAt(rest.near.shoulder, rest.near.elbow, rest.near.hand) < 165) fail('at the top the arms are not locked out');
    const chest = work.near.hand[0] - work.near.shoulder[0];
    if (chest < 0.01 || chest > 0.14) fail(`at the bottom the weight is not over the chest (${chest.toFixed(3)} from the shoulder)`);
    if (work.near.hand[1] < work.near.shoulder[1] + 0.06) fail('at the bottom the weight is inside the chest');
  }
  if (id === 'ohp' || id === 'db_standing_press') {
    balanced(rest, 0.025, 'racked');
    balanced(work, 0.025, 'locked out');
    near(work.near.hand[0], midfoot(work), 0.05, 'locked out, the bar is not over mid-foot');
    if (angleAt(work.near.shoulder, work.near.elbow, work.near.hand) < 165) fail('the arms do not lock out');
    near(rest.near.hand[1], rest.near.shoulder[1] + 0.03, 0.07, 'the start is not at shoulder height');
  }
  if (['pull_up', 'chin_up', 'negative_pull_up'].includes(id)) {
    const top = id === 'negative_pull_up' ? rest : work;
    const bottom = id === 'negative_pull_up' ? work : rest;
    const chin = point(top, 'chin');
    const bar = top.near.hand;
    if (chin[1] < bar[1] - 0.025) fail(`at the top the chin is ${(bar[1] - chin[1]).toFixed(3)} under the bar`);
    if (len(sub(bottom.near.hand, bottom.near.shoulder)) < BODY.upperArm + BODY.forearm - 0.03) fail('at the bottom the arms are not straight');
  }
  if (['db_curl', 'hammer_curl', 'cable_curl', 'band_curl', 'cable_pushdown', 'band_pushdown', 'db_overhead_extension'].includes(id)) {
    const moved = len(sub(work.near.elbow, rest.near.elbow));
    if (moved > 0.025) fail(`the elbow moves ${moved.toFixed(3)} (it should stay still)`);
    balanced(rest, 0.025, 'start');
    balanced(work, 0.025, 'end');
  }
  if (['db_lateral_raise', 'cable_lateral_raise', 'band_lateral_raise'].includes(id)) {
    near(work.near.hand[1], work.near.shoulder[1], 0.06, 'at the top the hands are not at shoulder height');
  }
  if (['reverse_lunge', 'db_reverse_lunge'].includes(id)) {
    if (work.far.knee[1] > 0.13) fail(`the back knee stays ${work.far.knee[1].toFixed(3)} off the floor`);
    const shin = angleAt(work.near.knee, work.near.ankle, add(work.near.ankle, [0, 1]));
    if (shin > 30) fail(`the front shin leans ${shin.toFixed(0)}°`);
    balanced(work, 0.03, 'bottom');
  }
  if (['split_squat', 'db_split_squat'].includes(id)) {
    if (work.far.knee[1] > 0.16) fail('the back knee stays high');
    const shin = angleAt(work.near.knee, work.near.ankle, add(work.near.ankle, [0, 1]));
    if (shin > 30) fail(`the front shin leans ${shin.toFixed(0)}°`);
  }
  if (['barbell_hip_thrust', 'db_hip_thrust', 'glute_bridge', 'sl_glute_bridge', 'slider_leg_curl'].includes(id)) {
    const line = angleAt(work.near.shoulder, work.hip, work.near.knee);
    if (line < 160) fail(`at the top the hips sag (${line.toFixed(0)}° at the hip)`);
  }
  if (['machine_calf_raise', 'db_calf_raise', 'calf_raise'].includes(id)) {
    if (work.near.heel[1] < 0.05) fail('the heels hardly rise');
    if (Math.abs(rest.near.heel[1]) > 0.012) fail('at the bottom the heels are not down');
  }
  if (id === 'leg_extension' && angleAt(work.hip, work.near.knee, work.near.ankle) < 165) fail('the knee does not straighten');
  if (id === 'lying_leg_curl' && angleAt(work.hip, work.near.knee, work.near.ankle) > 85) fail('the knee does not curl past 90°');
  if (['barbell_row', 'db_row', 'one_arm_db_row'].includes(id)) {
    if (rest.near.elbow[0] - work.near.elbow[0] < 0.08) fail('the elbow is not pulled back');
    near(rest.near.shoulder[0], rest.near.hand[0], 0.05, 'at the start the arm does not hang straight down');
  }
  return problems;
}

/** Every problem in the library. */
export function auditAll(): string[] {
  const out: string[] = [];
  for (const id of Object.keys(DEMOS)) out.push(...audit(id, DEMOS[id]));
  return out;
}
