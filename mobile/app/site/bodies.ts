/** Half-length figures for the first screen: each in the pose and with the thing they are known by (docs/squad-characters.md, section 2).
 *  Built the way the app builds them: a plain shirt, thick arms with a round hand, the app's own props. Same 100-wide card as headArt. */
import { LOOKS } from '../src/app/squad/rig';
import { PROPS } from '../src/app/squad/props';

type Who = 'juno' | 'milo' | 'rhea' | 'kai' | 'noa';
type P = [number, number];
const INK = 'stroke="#000" stroke-width="2.600" stroke-linejoin="round" stroke-linecap="round"';
const mid = (a: P, b: P, u: number): P => [a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u];
const line = (p: P[], w: number, c: string) => `<polyline points="${p.map(q => q.map(n => n.toFixed(1)).join()).join(' ')}" fill="none" stroke="${c}" stroke-width="${w}" stroke-linejoin="round" stroke-linecap="round"/>`;
const hand = (p: P) => `<circle cx="${p[0].toFixed(1)}" cy="${p[1].toFixed(1)}" r="7.600" fill="#fff" ${INK}/>`;
/** A prop at this size: its lines as thin as the figure's, and without the white edge it needs on white. */
const thing = (id: string, x: number, y: number, s: number, turn = 0) => `<g transform="translate(${x.toFixed(1)} ${y.toFixed(1)}) rotate(${turn.toFixed(1)}) scale(${s})">${PROPS[id].art
  .replace(/<path[^>]*stroke="#fff" stroke-width="13"[^>]*>/, '').replace(/stroke-width="(2\.[2-6]00)"/g, `stroke-width="${(2.6 / s).toFixed(2)}"`)}</g>`;

/** Shoulder, elbow, hand. The sleeve ends a little above the elbow, as in the app. */
const arm = (who: Who, s: P, e: P, h: P, w = 18, palm = true) => line([s, e, h], w, '#000') + line([mid(s, e, .4), e, h], w - 5.2, '#fff') + line([s, mid(s, e, .62)], w - 5.2, LOOKS[who].top).replace('stroke-linecap="round"', '') + line([s, s], w - 5.2, LOOKS[who].top) + (palm ? hand(h) : '');

/** Half the width of the shoulders, how high they sit, and how far they hang. */
const BUILD: Record<Who, [wide: number, top: number, drop: number]> = { juno: [28, 86, 7], milo: [24, 87, 6], rhea: [27, 86, 6], kai: [37, 85, 8], noa: [27, 88, 17] };

export const torso = (who: Who) => {
  const [w, y, d] = BUILD[who], l = 50 - w, r = 50 + w;
  return `<path d="M41 ${y - 3}C36 ${y} ${l + 8} ${y} ${l} ${y + d}L${l + 3} 260H${r - 3}L${r} ${y + d}C${r - 8} ${y} 64 ${y} 59 ${y - 3}z" fill="${LOOKS[who].top}" ${INK}/><path d="M42 66v${y - 68}q8 8 16 0V66" fill="#fff" ${INK}/>`;
};

/** Arms and what they hold, over the chest. `t` is seconds: nobody stands perfectly still. */
export const arms = (who: Who, t = 0): string => {
  const [w, y, d] = BUILD[who], l: P = [50 - w + 3, y + d + 5], r: P = [50 + w - 3, y + d + 5], sway = Math.sin(t * 1.7);
  switch (who) {
    case 'juno': { const x = 97 + 4 * Math.sin(t * 5); return arm(who, r, [96, 112], [x, 78]) + arm(who, l, [15, 131], [41, 138], 18, false) + thing('trophy', 51, 137 + sway, 1.5, -4) + hand([41, 137 + sway]); }
    case 'milo': return arm(who, l, [19, 130], [31, 128], 16, false) + arm(who, r, [81, 130], [69, 128], 16, false) + thing('notebook', 50, 122, 1.65) + hand([28, 127]) + hand([72, 127]);
    case 'rhea': return arm(who, r, [84, 131], [34, 127], 17, false) + arm(who, l, [16, 131], [70, 119], 17);
    case 'kai': { const h = 126 + 5 * Math.sin(t * .8); return arm(who, l, [11, 134], [33, h + 7], 21, false) + arm(who, r, [89, 134], [67, h + 7], 21, false) + thing('dumbbell', 50, h, 1.55) + hand([37, h + 6]) + hand([63, h + 6]); }
    case 'noa': return arm(who, l, [18, 141], [20, 175], 17) + arm(who, r, [84, 137], [62, 122 + sway], 17, false) + thing('cup', 57, 116 + sway, 1.6) + hand([63, 121 + sway]);
  }
};
