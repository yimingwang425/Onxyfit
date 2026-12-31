import { balance, Bilingual, Cue, Demo, figure, Gear, Limb, Pose, Ref, up, Vec } from './rig';

/**
 * The demo of every exercise in the library, as keyframes for the figure in rig.ts, with the one
 * or two things worth watching drawn over it. Drawn by us from how each lift moves: no footage and
 * no third-party artwork. Standing lifts are balanced (body and load over the middle of the foot)
 * by the rig rather than placed by eye; demo-audit.ts checks the rest.
 */

const ANKLE = 0.039;
const floor = (x = 0.02): Vec => [x, ANKLE];
const STAND: Vec = [0, 0.515];
const ik = (to: Vec, bend: 1 | -1 = 1, extra: Partial<Limb> = {}): Limb => ({ to, bend, ...extra });
const ang = (a1: number, a2: number, extra: Partial<Limb> = {}): Limb => ({ a: [a1, a2], ...extra });
const hang = ang(3, 4);
const T = (en: string, zh: string): Bilingual => ({ en, zh });

type Hold = 'none' | 'bar' | 'db' | 'kb';

function held(hold: Hold): Gear[] {
  return hold === 'bar' ? [{ k: 'plate', at: 'hands' }] : hold === 'db' ? [{ k: 'db', at: 'hands' }] : hold === 'kb' ? [{ k: 'kb', at: 'hands' }] : [];
}

/** A standing demo whose two poses are balanced over the feet with this much load (share of body mass). */
function standing(d: Demo, load = 0): Demo {
  const view = d.view ?? 'side';
  return { ...d, rest: balance(d.rest, d.gear, load, view), work: balance(d.work, d.gear, load, view) };
}

/**
 * A bridge or hip thrust at the top: the shoulders stay where they rest (floor or bench) and the
 * hips rise until shoulders, hips and knees make one straight line.
 */
function lockedOut(base: Pose, shoulders: Vec): Pose {
  let best = base;
  let straightest = -2;
  for (let t = -80; t >= -175; t -= 0.25) {
    const torsoDir = up(t);
    const pose: Pose = { ...base, torso: t, hip: [shoulders[0] - torsoDir[0] * 0.288, shoulders[1] - torsoDir[1] * 0.288] };
    const f = figure(pose);
    const a: Vec = [f.neck[0] - f.hip[0], f.neck[1] - f.hip[1]];
    const b: Vec = [f.near.knee[0] - f.hip[0], f.near.knee[1] - f.hip[1]];
    const cos = (a[0] * b[0] + a[1] * b[1]) / (Math.hypot(...a) * Math.hypot(...b));
    if (-cos > straightest) {
      straightest = -cos;
      best = pose;
    }
  }
  return best;
}

/** Where the neck is in a pose. */
const neckOf = (p: Pose): Vec => figure(p).neck;

// ------------------------------------------------------------------ cues used by several lifts

const C = {
  overMidfoot: (at: Ref = 'load'): Cue[] => [
    { k: 'plumb', at: 'midfoot', text: T('The weight stays over the middle of your foot.', '重量始终在脚掌中部正上方。') },
    { k: 'trace', at, text: T('', '') },
  ],
  depth: { k: 'level', at: 'knee', pose: 'work', text: T('Sit until your hip crease is level with your knees.', '蹲到髋部与膝盖齐平。') } as Cue,
  flatBack: { k: 'line', from: 'hip', to: 'neck', text: T('Back stays flat: hips to shoulders in one line.', '背部平直：从髋到肩一条直线。') } as Cue,
  bodyLine: { k: 'line', from: 'ankle', to: 'neck', text: T('One straight line from heels to shoulders.', '从脚跟到肩膀保持一条直线。') } as Cue,
  elbowStill: { k: 'pin', at: 'elbow', text: T('Your elbow stays where it is; only the forearm moves.', '肘部固定不动，只有前臂在动。') } as Cue,
  kneePivot: { k: 'pin', at: 'knee', text: T('Line your knee up with the machine’s pivot.', '膝盖对准器械的转轴。') } as Cue,
};

// ------------------------------------------------------------------ squats

function squat(hold: 'bw' | 'back' | 'goblet' | 'kb' | 'pause'): Demo {
  const goblet = ik([0.12, -0.1], -1, { rel: 'shoulder' });
  const arms: Record<typeof hold, [Limb, Limb]> = {
    bw: [ang(3, 6), ang(86, 90)],
    pause: [ang(3, 6), ang(86, 90)],
    back: [ang(-30, -155, { frame: 'torso', outOfPlane: true }), ang(-30, -155, { frame: 'torso', outOfPlane: true })],
    goblet: [goblet, goblet],
    kb: [goblet, goblet],
  };
  const gear: Gear[] = hold === 'back' ? [{ k: 'plate', at: 'back' }] : hold === 'goblet' ? [{ k: 'db', at: 'chest' }] : hold === 'kb' ? [{ k: 'kb', at: 'chest' }] : [];
  const load = hold === 'back' ? 0.8 : hold === 'goblet' || hold === 'kb' ? 0.25 : 0;
  const lean = hold === 'back' ? 42 : hold === 'bw' || hold === 'pause' ? 38 : 34;
  const cues: Cue[] = load ? [...C.overMidfoot(), C.depth] : [C.depth, { k: 'plumb', at: 'midfoot', text: T('Keep your weight over the middle of your foot, heels down.', '重心压在脚掌中部，脚跟不离地。') }];
  return standing(
    {
      first: 'lower',
      rest: { hip: STAND, torso: 3, legs: { near: ik(floor(0.03)) }, arms: { near: arms[hold][0] } },
      work: { hip: [-0.15, 0.2], torso: lean, head: -lean * 0.4, legs: { near: ik(floor(0.03)) }, arms: { near: arms[hold][1] } },
      gear,
      cues,
    },
    load,
  );
}

const boxPistol: Demo = (() => {
  const d = standing({
    first: 'lower',
    rest: { hip: STAND, torso: 4, legs: { near: ik(floor(0.03)), far: ang(25, 30) }, arms: { near: ang(75, 80) } },
    work: { hip: [-0.16, 0.32], torso: 38, head: -12, legs: { near: ik(floor(0.03)), far: ang(78, 82) }, arms: { near: ang(88, 90) } },
    cues: [{ k: 'trace', at: 'hip', text: T('Sit back to the box slowly, then stand on one leg.', '慢慢向后坐到箱子上，再单腿站起。') }],
  });
  // the box sits just under the hips at the bottom
  return { ...d, gear: [{ k: 'box', x: d.work.hip[0] - 0.2, w: 0.26, h: d.work.hip[1] - 0.07 }] };
})();

const legPress: Demo = {
  first: 'lower',
  rest: { hip: [-0.08, 0.32], torso: -55, head: 25, legs: { near: ik([0.33, 0.6], 1, { foot: 140 }) }, arms: { near: ang(35, 75) } },
  work: { hip: [-0.08, 0.32], torso: -55, head: 25, legs: { near: ik([0.13, 0.42], 1, { foot: 140 }) }, arms: { near: ang(35, 75) } },
  gear: [
    { k: 'bench', x: -0.19, w: 0.22, h: 0.26, angle: -55, back: 0.5 },
    { k: 'footplate' },
  ],
  cues: [{ k: 'trace', at: 'knee', text: T('Lower until your knees are near your chest, lower back stays on the pad.', '放到膝盖接近胸口，下背始终贴住靠垫。') }],
};

// ------------------------------------------------------------------ hinges

/** The bar in the hands right over the middle of the foot (feet at x = 0.02: mid-foot is about 0.06). */
const BAR_X = 0.062;

/**
 * The bar hanging from straight arms, the shoulders this far in front of it, at this hip height:
 * where the hips and torso have to be.
 */
function hangFrom(bar: Vec, ahead: number, hipY: number): { hip: Vec; torso: number } {
  const arm = 0.374;
  const shoulder: Vec = [bar[0] + ahead, bar[1] + Math.sqrt(arm * arm - ahead * ahead)];
  const dy = shoulder[1] - hipY;
  const dx = Math.sqrt(Math.max(0, 0.288 * 0.288 - dy * dy));
  return { hip: [shoulder[0] - dx, hipY], torso: (Math.atan2(dx, dy) * 180) / Math.PI };
}

const dlStart = hangFrom([BAR_X, 0.125], 0.04, 0.33);

const deadlift: Demo = {
  first: 'lift',
  rest: { ...dlStart, head: -20, legs: { near: ik(floor(0.02)) }, arms: { near: ik([BAR_X, 0.125], -1, { hang: true }) } },
  work: { hip: [0.055, 0.512], torso: -1, legs: { near: ik(floor(0.02)) }, arms: { near: ik([BAR_X, 0.44], -1, { hang: true }) } },
  gear: held('bar'),
  cues: [...C.overMidfoot(), C.flatBack],
};

function rdl(hold: Hold): Demo {
  const bottom = hangFrom([BAR_X, 0.2], 0.0, 0.46);
  return {
    first: 'lower',
    rest: { hip: [0.055, 0.512], torso: -1, legs: { near: ik(floor(0.02)) }, arms: { near: ik([BAR_X, 0.44], -1, { hang: true }) } },
    work: { ...bottom, head: -25, legs: { near: ik(floor(0.02)) }, arms: { near: ik([BAR_X, 0.2], -1, { hang: true }) } },
    gear: held(hold),
    cues: [{ k: 'trace', at: 'hip', text: T('Push your hips back; the weight slides down close to your legs.', '臀部向后推，重量贴着腿往下滑。') }, C.flatBack],
  };
}

const kbSwing: Demo = {
  first: 'lift',
  rest: { hip: [-0.15, 0.44], torso: 64, head: -25, legs: { near: ik(floor(0.05)) }, arms: { near: ang(-22, -22) } },
  work: { hip: [0.0, 0.528], torso: -2, legs: { near: ik(floor(0.05)) }, arms: { near: ang(88, 88) } },
  gear: held('kb'),
  cues: [
    { k: 'trace', at: 'hand', text: T('Snap your hips forward: the bell floats to chest height, arms relaxed.', '用髋部向前顶的力把壶荡到胸口高度，手臂放松。') },
  ],
};

const slRdl: Demo = standing({
  first: 'lower',
  rest: { hip: STAND, torso: 2, legs: { near: ik(floor(0.03)), far: ang(-6, -10) }, arms: { near: hang } },
  work: { hip: [0, 0.48], torso: 82, head: -10, legs: { near: ik(floor(0.03)), far: ang(-84, -86, { foot: -84 }) }, arms: { near: ang(1, 1) } },
  cues: [{ k: 'line', from: 'neck', to: 'farKnee', text: T('Chest and back leg move as one straight line, like a seesaw.', '上身和后腿像跷跷板一样连成一条直线。') }],
});

// ------------------------------------------------------------------ single leg

function lunge(hold: Hold): Demo {
  // the bottom: front shin near vertical, front thigh level, back knee just off the floor, weight mostly on the front foot
  const load = hold === 'none' ? 0 : 0.2;
  const rest = balance({ hip: STAND, torso: 3, legs: { near: ik(floor(0.03)), far: ik(floor(0.0)) }, arms: { near: hang } }, held(hold), load);
  return {
    first: 'lower',
    alt: true,
    rest,
    work: { hip: [-0.12, 0.3], torso: 6, legs: { near: ik(floor(0.1)), far: ik([-0.37, 0.094], 1, { foot: 215 }) }, arms: { near: hang } },
    gear: held(hold),
    cues: [{ k: 'trace', at: 'hip', text: T('Step back and drop straight down until the back knee nearly touches the floor.', '向后跨步，身体垂直下沉，后膝接近地面。') }],
  };
}

function splitSquat(hold: Hold): Demo {
  const rear: Limb = ik([-0.47, 0.34], 1, { foot: -110 });
  return {
    first: 'lower',
    rest: { hip: [-0.05, 0.46], torso: 4, legs: { near: ik(floor(0.18)), far: rear }, arms: { near: hang } },
    work: { hip: [-0.11, 0.3], torso: 14, head: -6, legs: { near: ik(floor(0.18)), far: rear }, arms: { near: hang } },
    gear: [{ k: 'bench', x: -0.8, w: 0.36, h: 0.3 }, ...held(hold)],
    cues: [{ k: 'trace', at: 'hip', text: T('Go straight down; the front foot stays flat and does the work.', '身体垂直下沉，前脚全脚掌踩实发力。') }],
  };
}

function stepUp(hold: Hold): Demo {
  return {
    first: 'lift',
    rest: { hip: [-0.03, 0.52], torso: 14, legs: { near: ik([0.16, 0.339]), far: ik(floor(-0.06)) }, arms: { near: hang } },
    work: { hip: [0.15, 0.828], torso: 3, legs: { near: ik([0.16, 0.339]), far: ik([0.1, 0.42], 1) }, arms: { near: hang } },
    gear: [{ k: 'box', x: 0.0, w: 0.42, h: 0.3 }, ...held(hold)],
    cues: [{ k: 'trace', at: 'hip', text: T('Push through the heel on the box; don’t bounce off the back foot.', '用箱子上那只脚的脚跟发力，后脚不要蹬地借力。') }],
  };
}

// ------------------------------------------------------------------ glutes and hamstrings

function hipThrust(hold: 'bar' | 'db'): Demo {
  const hands = ik([0.11, 0.06], -1, { rel: 'hip' });
  const rest: Pose = { hip: [-0.14, 0.13], torso: -60, head: 30, legs: { near: ik(floor(0.25)) }, arms: { near: hands } };
  return {
    first: 'lift',
    rest,
    work: lockedOut({ ...rest, head: 50 }, neckOf(rest)),
    gear: [{ k: 'bench', x: -0.78, w: 0.38, h: 0.26 }, hold === 'bar' ? { k: 'plate', at: 'hips' } : { k: 'db', at: 'hips' }],
    cues: [{ k: 'line', from: 'neck', to: 'knee', text: T('At the top, shoulders, hips and knees make one line; chin tucked.', '顶端时肩、髋、膝成一条直线，收下巴。') }],
  };
}

function bridge(single: boolean): Demo {
  const far = single ? ([ang(132, 134), ang(118, 120)] as const) : null;
  const rest: Pose = { hip: [-0.14, 0.07], torso: -90, head: 0, legs: { near: ik(floor(0.17)), ...(far ? { far: far[0] } : {}) }, arms: { near: ang(88, 88) } };
  return {
    first: 'lift',
    rest,
    work: lockedOut({ ...rest, head: 35, legs: { near: ik(floor(0.17)), ...(far ? { far: far[1] } : {}) } }, neckOf(rest)),
    cues: [{ k: 'line', from: 'neck', to: 'knee', text: T('Squeeze your glutes until shoulders, hips and knees line up.', '夹紧臀部，直到肩、髋、膝成一条直线。') }],
  };
}

const lyingLegCurl: Demo = {
  first: 'lift',
  rest: { hip: [-0.04, 0.37], torso: 92, head: -8, legs: { near: ang(-91, -91, { foot: -10 }) }, arms: { near: ik([0.31, 0.25], -1) } },
  work: { hip: [-0.04, 0.37], torso: 92, head: -8, legs: { near: ang(-91, -195, { foot: -100 }) }, arms: { near: ik([0.31, 0.25], -1) } },
  gear: [{ k: 'bench', x: -0.62, w: 0.95, h: 0.3 }, { k: 'roller', at: 'ankle' }],
  cues: [C.kneePivot],
};

const sliderRest: Pose = { hip: [-0.1, 0.15], torso: -100, head: 30, legs: { near: ik([0.36, 0.045], 1, { foot: 0 }) }, arms: { near: ang(88, 88) } };

const sliderCurl: Demo = {
  first: 'lift',
  rest: sliderRest,
  work: lockedOut({ ...sliderRest, head: 40, legs: { near: ik([0.12, 0.045], 1, { foot: 0 }) } }, neckOf(sliderRest)),
  gear: [{ k: 'slider', at: 'heel' }],
  cues: [{ k: 'line', from: 'neck', to: 'knee', text: T('Hips stay up as your heels slide in.', '脚跟往回滑时，臀部保持抬起。') }],
};

const legExtension: Demo = {
  first: 'lift',
  rest: { hip: [-0.12, 0.47], torso: -6, legs: { near: ang(88, 6) }, arms: { near: ang(30, 70) } },
  work: { hip: [-0.12, 0.47], torso: -6, legs: { near: ang(88, 86) }, arms: { near: ang(30, 70) } },
  gear: [{ k: 'bench', x: -0.26, w: 0.36, h: 0.42, angle: -8, back: 0.46 }, { k: 'roller', at: 'ankle' }],
  cues: [C.kneePivot],
};

function calfRaise(kind: 'machine' | 'db' | 'single'): Demo {
  const arms: Limb = kind === 'machine' ? ik([0.07, 0.03], -1, { rel: 'shoulder' }) : kind === 'single' ? ik([0.2, 0.02], -1, { rel: 'shoulder' }) : hang;
  const far: Partial<Pose['legs']> = kind === 'single' ? { far: ang(-12, -100, { foot: -100 }) } : {};
  const gear: Gear[] =
    kind === 'machine' ? [{ k: 'yoke', post: -0.32 }] : kind === 'single' ? [{ k: 'post', x: 0.27, h: 1.15 }] : held('db');
  return standing(
    {
      first: 'lift',
      rest: { hip: STAND, torso: 1, heel: 0, legs: { near: ik(floor(0.02)), ...far }, arms: { near: arms } },
      work: { hip: [0.03, 0.575], torso: 1, heel: 34, legs: { near: ik([0.055, ANKLE + 0.065]), ...far }, arms: { near: arms } },
      gear,
      cues: [{ k: 'trace', at: 'ankle', text: T('Rise as high as you can on the balls of your feet, pause, lower slowly.', '用前脚掌尽量踮高，停一下，再慢慢放下。') }],
    },
    kind === 'machine' ? 0.5 : 0,
  );
}

// ------------------------------------------------------------------ pushing

function benchPress(hold: 'bar' | 'db', incline = false): Demo {
  const path: Cue = {
    k: 'trace',
    at: 'hand',
    text: incline ? T('Lower to the upper chest, press up over your shoulders.', '下放到上胸，向上推到肩膀正上方。') : T('Lower to mid-chest, press back up over your shoulders.', '下放到胸口中部，再推回肩膀正上方。'),
  };
  if (incline) {
    return {
      first: 'lower',
      rest: { hip: [0.02, 0.33], torso: -58, head: 25, legs: { near: ik(floor(0.42)) }, arms: { near: ang(150, 150) } },
      work: { hip: [0.02, 0.33], torso: -58, head: 25, legs: { near: ik(floor(0.42)) }, arms: { near: ang(10, 152, { scale: [0.5, 1] }) } },
      gear: [{ k: 'bench', x: -0.06, w: 0.32, h: 0.27, angle: -58, back: 0.56 }, ...held(hold)],
      cues: [path],
    };
  }
  return {
    first: 'lower',
    rest: { hip: [0.13, 0.32], torso: -90, head: 0, legs: { near: ik(floor(0.38)) }, arms: { near: ang(178, 178) } },
    work: { hip: [0.13, 0.32], torso: -90, head: 0, legs: { near: ik(floor(0.38)) }, arms: { near: ang(16, 172, { scale: [0.5, 1] }) } },
    gear: [{ k: 'bench', x: -0.56, w: 0.92, h: 0.27 }, ...held(hold)],
    cues: [path],
  };
}

const machineChestPress: Demo = {
  first: 'lift',
  rest: { hip: [-0.06, 0.45], torso: -8, legs: { near: ik(floor(0.2)) }, arms: { near: ang(-50, 82, { scale: [0.6, 1] }) } },
  work: { hip: [-0.06, 0.45], torso: -8, legs: { near: ik(floor(0.2)) }, arms: { near: ang(82, 84) } },
  gear: [{ k: 'bench', x: -0.24, w: 0.34, h: 0.42, angle: -8, back: 0.52 }, { k: 'handle', at: 'hands' }],
  cues: [{ k: 'trace', at: 'hand', text: T('Press straight out at chest height; shoulder blades stay on the pad.', '在胸口高度向前推，肩胛骨贴住靠背。') }],
};

/** A push-up: the body pivots on the toes, hands under the shoulders at handY, feet at feetY. */
function pushUp(handY = 0, feetY = 0): Demo {
  const ankle: Vec = [-0.66, 0.095 + feetY];
  const at = (lean: number, handX: number): Pose => {
    const r = (lean * Math.PI) / 180;
    const hip: Vec = [ankle[0] + 0.488 * Math.sin(r), ankle[1] + 0.488 * Math.cos(r)];
    return { hip, torso: lean, head: -4, legs: { near: ik(ankle, 1, { foot: -28 }) }, arms: { near: ik([handX, handY + 0.022], -1) } };
  };
  // the bottom: the chest a fist above the hands, hands just behind the shoulders;
  // the top: the same line of the body rotated up about the feet until the arms are straight
  const shoulder = (lean: number): Vec => {
    const r = (lean * Math.PI) / 180;
    return [ankle[0] + (0.488 + 0.288) * Math.sin(r), ankle[1] + (0.488 + 0.288) * Math.cos(r)];
  };
  let bottom = 10;
  while (shoulder(bottom)[1] - (handY + 0.022) > 0.17 && bottom < 110) bottom += 0.05;
  const hand: Vec = [shoulder(bottom)[0] - 0.04, handY + 0.022];
  const topFor = (h: Vec) => {
    let t = bottom;
    while (Math.hypot(shoulder(t - 0.05)[0] - h[0], shoulder(t - 0.05)[1] - h[1]) < 0.3755 && t > 0) t -= 0.05;
    return t;
  };
  let top = topFor(hand);
  // feet up: past level the shoulders swing back on the way down, so the hands go under them at the top
  for (let i = 0; i < 6 && bottom > 90; i++) {
    hand[0] = (shoulder(top)[0] + shoulder(bottom)[0]) / 2;
    top = topFor(hand);
  }
  const handX = hand[0];
  const gear: Gear[] = handY > 0 ? [{ k: 'box', x: handX - 0.18, w: 0.36, h: handY }] : feetY > 0 ? [{ k: 'box', x: ankle[0] - 0.16, w: 0.34, h: feetY }] : [];
  return {
    first: 'lower',
    rest: at(top, handX),
    work: at(bottom, handX),
    gear,
    cues: [C.bodyLine],
  };
}

const pikePushUp: Demo = {
  first: 'lower',
  rest: { hip: [-0.25, 0.56], torso: 125, head: 15, legs: { near: ik([-0.39, 0.095], 1, { foot: -30 }) }, arms: { near: ik([0.03, 0.022], -1) } },
  work: { hip: [-0.21, 0.5], torso: 150, head: 20, legs: { near: ik([-0.39, 0.095], 1, { foot: -30 }) }, arms: { near: ik([0.03, 0.022], -1) } },
  cues: [{ k: 'trace', at: 'head', text: T('Hips high; lower the top of your head to just in front of your hands.', '臀部抬高，头顶往双手前方的地面落。') }],
};

function press(hold: 'bar' | 'db', seated: boolean, machine = false): Demo {
  const path: Cue[] = [{ k: 'trace', at: 'hand', text: T('Press straight up until your arms lock out overhead.', '垂直向上推，直到手臂在头顶伸直。') }];
  const rack: Limb = ang(22, 172, { scale: [0.72, 1] });
  const lock: Limb = ang(177, 178);
  if (!seated) {
    return standing(
      {
        first: 'lift',
        rest: { hip: STAND, torso: -1, head: 0, legs: { near: ik(floor(0.03)) }, arms: { near: rack } },
        work: { hip: STAND, torso: 0, head: 6, legs: { near: ik(floor(0.03)) }, arms: { near: lock } },
        gear: held(hold),
        cues: [{ k: 'plumb', at: 'midfoot', text: T('The bar goes straight up over the middle of your foot.', '杠铃垂直上推，始终在脚掌中部正上方。') }, { k: 'trace', at: 'load', text: T('', '') }],
      },
      hold === 'bar' ? 0.45 : 0.3,
    );
  }
  const hip: Vec = [-0.02, 0.31];
  return {
    first: 'lift',
    rest: { hip, torso: -5, legs: { near: ik(floor(0.29)) }, arms: { near: rack } },
    work: { hip, torso: -5, legs: { near: ik(floor(0.29)) }, arms: { near: lock } },
    gear: [{ k: 'bench', x: -0.22, w: 0.34, h: 0.27, angle: -6, back: machine ? 0.62 : 0.48 }, ...(machine ? [{ k: 'handle', at: 'hands' } as Gear] : held(hold))],
    cues: path,
  };
}

// ------------------------------------------------------------------ pulling

function bentRow(hold: 'bar' | 'db'): Demo {
  return {
    first: 'lift',
    rest: { hip: [-0.13, 0.46], torso: 68, head: -20, legs: { near: ik(floor(0.02)) }, arms: { near: ik([0.14, 0.19], -1) } },
    work: { hip: [-0.13, 0.46], torso: 68, head: -20, legs: { near: ik(floor(0.02)) }, arms: { near: ik([0.01, 0.4], -1) } },
    gear: held(hold),
    cues: [{ k: 'trace', at: 'elbow', text: T('Drive your elbows back toward your hips; the torso stays still.', '手肘向后拉向髋部，上身保持不动。') }, C.flatBack],
  };
}

const oneArmRow: Demo = {
  first: 'lift',
  rest: { hip: [-0.12, 0.52], torso: 85, head: -15, legs: { near: ik(floor(-0.03)), far: ik([-0.42, 0.5], 1, { foot: -95 }) }, arms: { near: ik([0.17, 0.22], -1), far: ik([0.22, 0.5], -1) } },
  work: { hip: [-0.12, 0.52], torso: 85, head: -15, legs: { near: ik(floor(-0.03)), far: ik([-0.42, 0.5], 1, { foot: -95 }) }, arms: { near: ik([0.05, 0.42], -1), far: ik([0.22, 0.5], -1) } },
  gear: [{ k: 'bench', x: -0.52, w: 0.84, h: 0.46 }, ...held('db')],
  cues: [{ k: 'trace', at: 'elbow', text: T('Pull the dumbbell toward your hip, not your shoulder.', '把哑铃往髋部方向拉，而不是往肩膀拉。') }],
};

const cableRow: Demo = {
  first: 'lift',
  rest: { hip: [-0.26, 0.17], torso: 22, legs: { near: ik([0.18, 0.12], 1, { foot: 170 }) }, arms: { near: ik([0.22, 0.4], -1) } },
  work: { hip: [-0.26, 0.17], torso: -6, legs: { near: ik([0.18, 0.12], 1, { foot: 170 }) }, arms: { near: ik([-0.1, 0.33], -1) } },
  gear: [{ k: 'cable', from: [0.46, 0.33] }, { k: 'box', x: -0.44, w: 0.32, h: 0.13 }, { k: 'pad', a: [0.25, 0.03], b: [0.25, 0.25] }],
  cues: [{ k: 'trace', at: 'hand', text: T('Pull the handle to your belly and squeeze your shoulder blades.', '把手柄拉到腹部，夹紧肩胛骨。') }],
};

const bandRow: Demo = standing({
  first: 'lift',
  rest: { hip: STAND, torso: 0, legs: { near: ik(floor(0.03)) }, arms: { near: ik([0.4, 0.72], -1) } },
  work: { hip: STAND, torso: 0, legs: { near: ik(floor(0.03)) }, arms: { near: ik([0.02, 0.58], -1) } },
  gear: [{ k: 'band', from: [0.78, 0.72] }, { k: 'post', x: 0.8, h: 1.1 }],
  cues: [{ k: 'trace', at: 'elbow', text: T('Elbows back past your ribs, chest up.', '手肘向后拉过肋骨，挺胸。') }],
});

const doorframeRow: Demo = {
  first: 'lift',
  rest: { hip: [-0.07, 0.42], torso: -40, head: 10, legs: { near: ik(floor(0.25)) }, arms: { near: ik([0.08, 0.72], -1) } },
  work: { hip: [0.08, 0.505], torso: -20, head: 5, legs: { near: ik(floor(0.25)) }, arms: { near: ik([0.08, 0.72], -1) } },
  gear: [{ k: 'post', x: 0.11, h: 1.15 }],
  cues: [C.bodyLine],
};

const BAR: Vec = [0.04, 1.34];

function pullUp(first: 'lift' | 'lower'): Demo {
  const bottom: Pose = { hip: [-0.01, 0.69], torso: -5, head: 0, legs: { near: ang(10, -25) }, arms: { near: ik(BAR, -1) } };
  const top: Pose = { hip: [-0.05, 1.0], torso: -10, head: 10, legs: { near: ang(12, -30) }, arms: { near: ik(BAR, -1) } };
  const cue: Cue = { k: 'level', at: 'hand', text: T('Pull until your chin is over the bar, then lower all the way.', '拉到下巴过杠，再完全放下。') };
  return first === 'lift'
    ? { first, rest: bottom, work: top, gear: [{ k: 'bar', at: BAR }], cues: [cue] }
    : { first: 'lower', rest: top, work: bottom, gear: [{ k: 'bar', at: BAR }], cues: [{ ...cue, text: T('Start with your chin over the bar and take 3–5 seconds to lower.', '从下巴过杠开始，用 3–5 秒慢慢放下。') }] };
}

const hangingKneeRaise: Demo = {
  first: 'lift',
  rest: { hip: [-0.01, 0.69], torso: -3, legs: { near: ang(3, 0) }, arms: { near: ik(BAR, -1) } },
  work: { hip: [0.01, 0.7], torso: -16, legs: { near: ang(102, 12) }, arms: { near: ik(BAR, -1) } },
  gear: [{ k: 'bar', at: BAR }],
  cues: [{ k: 'level', at: 'hip', pose: 'work', text: T('Knees to hip height without swinging.', '膝盖抬到髋部高度，身体不要晃。') }],
};

function pulldown(kind: 'cable' | 'band'): Demo {
  const from: Vec = [0.1, 1.3];
  if (kind === 'band') {
    return standing({
      first: 'lift',
      rest: { hip: STAND, torso: -5, legs: { near: ik(floor(0.03)) }, arms: { near: ik([0.12, 1.15], -1) } },
      work: { hip: STAND, torso: -6, legs: { near: ik(floor(0.03)) }, arms: { near: ik([0.04, 0.86], 1) } },
      gear: [{ k: 'band', from }, { k: 'bar', at: from }],
      cues: [{ k: 'trace', at: 'elbow', text: T('Pull your elbows down to your sides.', '手肘向下拉到身体两侧。') }],
    });
  }
  const hip: Vec = [-0.05, 0.3];
  return {
    first: 'lift',
    rest: { hip, torso: -6, legs: { near: ik(floor(0.25)) }, arms: { near: ik([0.07, 0.93], -1) } },
    work: { hip, torso: -16, head: 10, legs: { near: ik(floor(0.25)) }, arms: { near: ik([0.04, 0.68], 1) } },
    gear: [{ k: 'cable', from }, { k: 'box', x: -0.24, w: 0.32, h: 0.26 }, { k: 'pad', a: [0.08, 0.38], b: [0.2, 0.38] }],
    cues: [{ k: 'trace', at: 'hand', text: T('Pull the bar to your upper chest, leaning back only slightly.', '把杆拉到上胸，身体只微微后仰。') }],
  };
}

// ------------------------------------------------------------------ arms

function curl(gear: Gear[], load = 0.1): Demo {
  return standing(
    {
      first: 'lift',
      rest: { hip: STAND, torso: 0, legs: { near: ik(floor(0.03)) }, arms: { near: ang(2, 5) } },
      work: { hip: STAND, torso: 0, legs: { near: ik(floor(0.03)) }, arms: { near: ang(6, 148) } },
      gear,
      cues: [C.elbowStill],
    },
    load,
  );
}

function pushdown(gear: Gear[]): Demo {
  return standing({
    first: 'lift',
    rest: { hip: STAND, torso: 10, legs: { near: ik(floor(0.03)) }, arms: { near: ang(8, 118) } },
    work: { hip: STAND, torso: 10, legs: { near: ik(floor(0.03)) }, arms: { near: ang(5, 4) } },
    gear,
    cues: [C.elbowStill],
  });
}

const overheadExtension: Demo = standing(
  {
    first: 'lift',
    rest: { hip: STAND, torso: 0, legs: { near: ik(floor(0.03)) }, arms: { near: ang(172, 330) } },
    work: { hip: STAND, torso: 0, legs: { near: ik(floor(0.03)) }, arms: { near: ang(174, 178) } },
    gear: held('db'),
    cues: [C.elbowStill],
  },
  0.1,
);

const benchDip: Demo = {
  first: 'lower',
  rest: { hip: [-0.12, 0.45], torso: 2, legs: { near: ik(floor(0.16)) }, arms: { near: ik([-0.16, 0.452], -1) } },
  work: { hip: [-0.1, 0.27], torso: 6, legs: { near: ik(floor(0.16)) }, arms: { near: ik([-0.16, 0.452], -1) } },
  gear: [{ k: 'bench', x: -0.55, w: 0.42, h: 0.43 }],
  cues: [{ k: 'trace', at: 'hip', text: T('Lower straight down, close to the bench, until your upper arms are level.', '贴着凳子垂直下沉，到大臂与地面平行。') }],
};

// ------------------------------------------------------------------ shoulders, seen from the front

/** Seen from the front the legs hang straight from the hips (a bend would point at the viewer). */
const FRONT_LEGS = { near: ik([0.09, ANKLE], 1, { straight: true }) };
const FRONT_STAND: Vec = [0, 0.527];

function lateralRaise(gear: Gear[], oneArm = false): Demo {
  const far = oneArm ? { far: ang(-4, -4) } : {};
  return {
    view: 'front',
    first: 'lift',
    rest: { hip: FRONT_STAND, torso: 0, legs: FRONT_LEGS, arms: { near: ang(12, 14), ...far } },
    work: { hip: FRONT_STAND, torso: 0, legs: FRONT_LEGS, arms: { near: ang(86, 92), ...far } },
    gear,
    cues: [{ k: 'level', at: 'shoulder', text: T('Raise to shoulder height, leading with the elbows, no higher.', '手肘带动向两侧抬到与肩同高，不要更高。') }],
  };
}

const reverseFly: Demo = {
  view: 'front',
  first: 'lift',
  rest: { hip: [0, 0.48], torso: 0, torsoScale: 0.42, head: 0, legs: { near: ik([0.09, ANKLE], 1, { straight: true }) }, arms: { near: ang(8, 10) } },
  work: { hip: [0, 0.48], torso: 0, torsoScale: 0.42, head: 0, legs: { near: ik([0.09, ANKLE], 1, { straight: true }) }, arms: { near: ang(78, 84) } },
  gear: held('db'),
  cues: [{ k: 'level', at: 'shoulder', text: T('Bent over, open your arms wide to shoulder level and squeeze your upper back.', '俯身，双臂向两侧打开到与肩平，夹紧上背。') }],
};

const pullApart: Demo = {
  view: 'front',
  first: 'lift',
  rest: { hip: FRONT_STAND, torso: 0, legs: FRONT_LEGS, arms: { near: ik([0.05, 0.8], 1, { straight: true }) } },
  work: { hip: FRONT_STAND, torso: 0, legs: FRONT_LEGS, arms: { near: ik([0.46, 0.81], 1, { straight: true }) } },
  gear: [{ k: 'bandBetween' }],
  cues: [{ k: 'level', at: 'shoulder', text: T('Arms straight at shoulder height; pull the band to your chest.', '手臂伸直保持在肩高，把弹力带拉到胸前。') }],
};

const facePull: Demo = standing({
  first: 'lift',
  rest: { hip: STAND, torso: -4, legs: { near: ik(floor(0.03)) }, arms: { near: ik([0.44, 0.9], -1) } },
  work: { hip: STAND, torso: -4, legs: { near: ik(floor(0.03)) }, arms: { near: ik([0.08, 0.93], 1) } },
  gear: [{ k: 'cable', from: [0.8, 0.92] }],
  cues: [{ k: 'trace', at: 'elbow', text: T('Pull the rope to your face with your elbows high.', '手肘抬高，把绳索拉到脸前。') }],
});

const proneY: Demo = {
  first: 'lift',
  rest: { hip: [-0.15, 0.075], torso: 90, head: -5, legs: { near: ang(-90, -90, { foot: -8 }) }, arms: { near: ang(97, 97) } },
  work: { hip: [-0.15, 0.075], torso: 90, head: -12, legs: { near: ang(-90, -90, { foot: -8 }) }, arms: { near: ang(112, 112) } },
  cues: [{ k: 'trace', at: 'hand', text: T('Lift your arms using your upper back; your lower back stays relaxed.', '用上背的力量抬起手臂，下背放松。') }],
};

// ------------------------------------------------------------------ core

const plankPose = (hipY: number): Pose => ({ hip: [-0.2, hipY], torso: 79, head: -6, legs: { near: ik([-0.66, 0.095], 1, { foot: -28 }) }, arms: { near: ang(2, 90) } });

const plank: Demo = {
  first: 'hold',
  rest: plankPose(0.19),
  work: plankPose(0.185),
  cues: [C.bodyLine],
};

/**
 * Seen from the front: the body one straight line from the stacked feet to the head, the bottom
 * elbow straight under the bottom shoulder (forearm pointing at the viewer), the top arm up.
 */
const sidePlankPose = (lift: number): Pose => {
  const t = 74.4;
  const leg = ang(-t, -t);
  return { hip: [-0.05, 0.249 + lift], torso: t, head: 0, legs: { near: leg, far: leg }, arms: { near: ang(0, 90, { scale: [1, 0.2] }), far: ang(180, 180) } };
};

const sidePlank: Demo = {
  view: 'front',
  first: 'hold',
  rest: sidePlankPose(0),
  work: sidePlankPose(0.006),
  cues: [{ k: 'line', from: 'ankle', to: 'neck', text: T('Hips up: ankles, hips and shoulders in one line.', '抬起髋部：脚踝、髋、肩成一条直线。') }],
};

const deadBug: Demo = {
  first: 'lift',
  alt: true,
  rest: { hip: [0.05, 0.075], torso: -90, legs: { near: ang(180, 90), far: ang(180, 90) }, arms: { near: ang(180, 180), far: ang(180, 180) } },
  work: { hip: [0.05, 0.075], torso: -90, legs: { near: ang(180, 90), far: ang(98, 98) }, arms: { near: ang(262, 262), far: ang(180, 180) } },
  cues: [{ k: 'level', at: 'hip', text: T('Lower back stays pressed into the floor as the arm and opposite leg reach out.', '手臂和对侧腿伸出时，下背始终贴地。') }],
};

const cableCrunch: Demo = {
  first: 'lift',
  rest: { hip: [0.02, 0.285], torso: 12, legs: { near: ik([-0.22, 0.055], 1, { foot: -95 }) }, arms: { near: ik([0.06, 0.12], -1, { rel: 'shoulder' }) } },
  work: { hip: [-0.01, 0.275], torso: 72, head: 10, legs: { near: ik([-0.22, 0.055], 1, { foot: -95 }) }, arms: { near: ik([0.06, 0.12], -1, { rel: 'shoulder' }) } },
  gear: [{ k: 'cable', from: [0.14, 1.28] }],
  cues: [{ k: 'pin', at: 'hip', text: T('Curl your ribs toward your hips; the hips stay put.', '把肋骨卷向髋部，髋部不动。') }],
};

// ------------------------------------------------------------------ the library

export const DEMOS: Record<string, Demo> = {
  back_squat: squat('back'),
  leg_press: legPress,
  goblet_squat: squat('goblet'),
  kb_goblet_squat: squat('kb'),
  bw_squat: squat('bw'),
  pause_squat: squat('pause'),
  box_pistol: boxPistol,
  deadlift,
  barbell_rdl: rdl('bar'),
  db_rdl: rdl('db'),
  kb_swing: kbSwing,
  sl_rdl: slRdl,
  db_split_squat: splitSquat('db'),
  db_reverse_lunge: lunge('db'),
  db_step_up: stepUp('db'),
  reverse_lunge: lunge('none'),
  split_squat: splitSquat('none'),
  barbell_hip_thrust: hipThrust('bar'),
  db_hip_thrust: hipThrust('db'),
  glute_bridge: bridge(false),
  sl_glute_bridge: bridge(true),
  lying_leg_curl: lyingLegCurl,
  slider_leg_curl: sliderCurl,
  leg_extension: legExtension,
  machine_calf_raise: calfRaise('machine'),
  db_calf_raise: calfRaise('db'),
  calf_raise: calfRaise('single'),
  bench_press: benchPress('bar'),
  db_bench_press: benchPress('db'),
  machine_chest_press: machineChestPress,
  db_incline_press: benchPress('db', true),
  push_up: pushUp(),
  incline_push_up: pushUp(0.42),
  decline_push_up: pushUp(0, 0.38),
  ohp: press('bar', false),
  db_shoulder_press: press('db', true),
  machine_shoulder_press: press('db', true, true),
  db_standing_press: press('db', false),
  pike_push_up: pikePushUp,
  barbell_row: bentRow('bar'),
  cable_row: cableRow,
  one_arm_db_row: oneArmRow,
  db_row: bentRow('db'),
  band_row: bandRow,
  doorframe_row: doorframeRow,
  pull_up: pullUp('lift'),
  lat_pulldown: pulldown('cable'),
  chin_up: pullUp('lift'),
  negative_pull_up: pullUp('lower'),
  band_pulldown: pulldown('band'),
  db_curl: curl(held('db')),
  cable_curl: curl([{ k: 'cable', from: [0.32, 0.08] }], 0),
  hammer_curl: curl(held('db')),
  band_curl: curl([{ k: 'band', from: [0.06, 0.01] }], 0),
  cable_pushdown: pushdown([{ k: 'cable', from: [0.3, 1.3] }]),
  db_overhead_extension: overheadExtension,
  close_push_up: pushUp(),
  bench_dip: benchDip,
  band_pushdown: pushdown([{ k: 'band', from: [0.3, 1.3] }]),
  db_lateral_raise: lateralRaise(held('db')),
  cable_lateral_raise: lateralRaise([{ k: 'cable', from: [-0.42, 0.08] }], true),
  band_lateral_raise: lateralRaise([{ k: 'band', from: [0.1, 0.01] }]),
  face_pull: facePull,
  db_reverse_fly: reverseFly,
  band_pull_apart: pullApart,
  prone_y_raise: proneY,
  plank,
  dead_bug: deadBug,
  side_plank: sidePlank,
  hanging_knee_raise: hangingKneeRaise,
  cable_crunch: cableCrunch,
};
