/** The product page at onyx-fit.app. The app itself is on the phone; build:web puts this page in front of it on the web. */
import { INTRO } from '../src/app/squad/cast';
import { Face, LOOKS, headArt } from '../src/app/squad/rig';
import { arms, torso } from './bodies';
import { Clip } from '../src/app/squad/stage';

/** Fill these in as they come: an empty one shows as "being prepared". ios: a TestFlight or App Store link. icp: the filing number. */
const LINKS = { ios: '', android: '', icp: '' };

type Who = keyof typeof INTRO;
type Two = [zh: string, en: string];
const $ = (id: string) => document.getElementById(id)!;
const two = ([zh, en]: Two) => `<span lang="zh">${zh}</span><span lang="en">${en}</span>`;

const CAST: [Who, Two, Two, Two][] = [
  ['juno', ['朱诺', 'Juno'], ['你一到，颁奖典礼就开始。', 'The ceremony starts when you arrive.'], ['你多举了一公斤，也要给你颁个奖。彩排没有一次顺利。', 'Lift one more kilo and there will be an award for it. No rehearsal has gone well so far.']],
  ['milo', ['米洛', 'Milo'], ['都说来撸铁。我撸了一排，铁一点反应都没有。', 'They said pump iron. I pumped. The iron stayed the same size.'], ['刚开始健身，别人说什么都当真。', 'New to the gym, and believes everything people say there.']],
  ['rhea', ['芮雅', 'Rhea'], ['我没在记分。现在是 4 比 3。', 'I’m not keeping score. It’s 4–3.'], ['说话不好听。老在偷偷跟你比，你一看过去就扭头。', 'Not one for kind words. Secretly competes with you, then looks away when you notice.']],
  ['kai', ['阿凯', 'Kai'], ['不急。杠铃会等。', 'No rush. The bar will wait.'], ['放个哑铃慢得要命，门口有风都要重来。', 'Takes forever to put a dumbbell down. If there was a draft, it doesn’t count.']],
  ['noa', ['诺亚', 'Noa'], ['我有十一分钟。来吧。', 'I have eleven minutes. Go.'], ['老在加班。本来想少练两组，结果又多练了。', 'Always working late. Came in to do less, ended up doing more again.']],
];
const PHONES: [string, Two, Two][] = [
  ['today', ['今天要做的都在这一页', 'Today, all on one page'], ['练哪几个动作、三餐吃什么，从上往下做就行。昨天没去的话，它会问你要不要挪。', 'Which exercises, what to eat. If you missed yesterday, it asks whether to move it.']],
  ['train', ['不用猜该上多重', 'No guessing how heavy to go'], ['上次每组都做满了，这次就给你加一点。没做过的动作，点开看演示。', 'Finished every set last time? It adds a little. New exercise? Open the demo.']],
  ['order', ['出去吃饭，拍一下菜单', 'Eating out? Snap the menu'], ['它知道你今天还能吃多少，会告诉你点哪几道合适。外卖页面的截图也行。', 'It tells you which dishes fit what you have left today. Delivery app screenshots work too.']],
  ['review', ['练了一周，到底有没有用', 'So, is it working?'], ['体重没动，不一定是白练。每周它会把原因讲清楚，再让你选一件下周要做的事。', 'The scale can stand still while things change. Each week it explains, and you pick one thing to do next.']],
];
const VERSUS: [Two, Two][] = [
  [['问聊天 AI', 'Asking a chatbot'], ['用 OnyxFit', 'Using OnyxFit']],
  [['计划给得很快，你练没练它不知道', 'Writes a plan in seconds, then has no idea whether you did it'], ['练了哪几天、漏了哪天，都有记录', 'Has a record of the days you trained and the ones you missed']],
  [['经常要从头说一遍自己的情况', 'You often have to explain yourself from the start'], ['你上次举了多重它记着，这次的重量直接给你定好', 'It has your last weights and sets today’s from them']],
  [['一般你问了它才说', 'Usually waits for you to ask'], ['漏练了或者吃多了，它会先来问你怎么调，你同意了才改', 'Miss a workout or eat a lot and it comes to you with a fix. Nothing changes until you say yes']],
  [['热量多少，靠它估', 'Guesses the calories'], ['热量是查营养数据库算出来的', 'Looks calories up in a nutrition database']],
];

/** With reduced motion the page is the same page, laid out flat and standing still. */
const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
document.documentElement.classList.toggle('live', !still);

$('versus').innerHTML = VERSUS.map((row, i) => row.map((t, n) => `<div class="up${i ? '' : ' head'}" style="--n:${n}">${two(t)}</div>`).join('')).join('');
const screens = (id: string, title: Two) => ['zh', 'en'].map((l, n) => `<img lang="${l}" src="/site/img/${id}-${l}.webp" width="600" height="1298" loading="lazy" alt="${title[n]}">`).join('');
$('shots').innerHTML = PHONES.map(([id, title, text]) => `<div>${still ? screens(id, title) : ''}<h3>${two(title)}</h3><p>${two(text)}</p></div>`).join('');
if (!still) $('glass').innerHTML = PHONES.map(([id, title]) => `<div>${screens(id, title)}</div>`).join('');
const said = (line: Two): Two => [`“${line[0]}”`, `“${line[1]}”`];
$('walls').innerHTML = CAST.map(([k, name], i) => `<a href="#${k}" class="wall" style="--c:${LOOKS[k].top};--i:${i};--z:${i < 2 ? 1 - i : 6 - i}" aria-label="${name.join(' ')}"><svg viewBox="0 0 76 100" aria-hidden="true"></svg></a>`).join('');
$('pin').innerHTML = CAST.map(([k, name, line, about]) => `<article class="act" id="${k}" style="--c:${LOOKS[k].top}"><svg aria-hidden="true"></svg><div class="says"><h3>${two(said(line))}</h3><p>${two([`${name[0]}：${about[0]}`, `${name[1]}. ${about[1]}`])}</p></div></article>`).join('');

const store = (name: Two, link: string, ready: Two, soon: Two) => `<${link ? `a href="${link}"` : 'div'} class="store"><b>${two(name)}</b><span>${two(link ? ready : soon)}</span></${link ? 'a' : 'div'}>`;
$('stores').innerHTML = store(['iPhone 版', 'iPhone'], LINKS.ios, ['点这里安装', 'Tap to install'], ['准备中', 'Coming soon']) + store(['安卓版', 'Android'], LINKS.android, ['点这里下载', 'Tap to download'], ['准备中', 'Coming soon']);
if (LINKS.icp) { $('icp').textContent = LINKS.icp; $('icp').hidden = false; }

$('lang').onclick = () => {
  const lang = document.documentElement.lang === 'zh' ? 'en' : 'zh';
  document.documentElement.lang = lang;
  try { localStorage.setItem('lang', lang); } catch { /* private browsing: it lasts for this visit */ }
};
try { if (localStorage.getItem('authenticationToken')) $('moved').classList.add('on'); } catch { /* as above */ }
if (location.pathname !== '/') $('inapp').classList.add('on');

// ---- the figures. How they are drawn is the app's (src/app/squad); here is only the light, the room and the camera.
const clamp = (v: number, a = 0, b = 1) => Math.min(b, Math.max(a, v));
const mix = (a: number, b: number, u: number) => a + (b - a) * u;
const smooth = (u: number) => u * u * (3 - 2 * u);
const FOOT = /<ellipse cx="([-\d.]+)" cy="[-\d.]+" rx="\d+" ry="6" fill="#000" opacity=".08"\/>/;
/** The white edges that keep dark shapes apart take the colour of the wall, or they look like a sticker. */
const EDGE = /stroke="#fff" stroke-width="(4\.500|13|1[6-9]\.\d|2\d\.\d)"/g;

class Player {
  readonly clip: Clip;
  readonly mid: number;
  readonly wide: number;
  readonly tall: number;
  /** Seconds into the act, and how far off the middle they are. */
  t = 0;
  off = 0;
  constructor(readonly who: Who) {
    this.clip = new Clip({ cast: [who], steps: INTRO[who] });
    const { box, tall } = this.clip.view;
    this.mid = (box[0] + box[1]) / 2; this.wide = box[1] - box[0]; this.tall = tall - 44;
  }
  /** One frame with its shadow on the floor. x: the middle of the picture; follow: how far the camera goes along with them. */
  draw(x: number, y: number, zoom: number, wall: string, follow = 0): string {
    const art = this.clip.render(this.t).replace(/^<g[^>]*><path[^>]*>/, '').replace(/<\/g>$/, ''), foot = Number(FOOT.exec(art)?.[1] ?? this.mid);
    this.off = (foot - this.mid) * (1 - follow);
    const body = art.replace(FOOT, m => m.replace('.08', '.2')).replace(EDGE, `stroke="${wall}" stroke-width="$1"`);
    const flat = art.replace(FOOT, '').replace(EDGE, 'stroke="none"').replace(/(fill|stroke)="#[0-9a-fA-F]+"/g, '$1="#000"');
    return `<g transform="translate(${x.toFixed(1)} ${y.toFixed(1)}) scale(${zoom.toFixed(3)}) translate(${(-mix(this.mid, foot, follow)).toFixed(1)} 0)"><g transform="matrix(1 0 -.95 .3 0 0)" opacity=".15">${flat}</g>${body}</g>`;
  }
}
const size = (el: Element) => { const r = el.getBoundingClientRect(); return [r.width, r.height]; };
const seen = (el: Element) => { const r = el.getBoundingClientRect(); return r.bottom > 0 && r.top < innerHeight; };
const frames: ((now: number, dt: number) => void)[] = [];

/** Where the visitor's hand is, and when it last moved. */
const hand = { x: 0, y: 0, at: -1e9 };
for (const kind of ['pointermove', 'pointerdown'] as const) addEventListener(kind, e => { hand.x = e.clientX; hand.y = e.clientY; hand.at = performance.now(); }, { passive: true });

/** How each of them turns their head: stiffness and damping. Juno bounces, Milo snaps to attention, Kai takes his time, Noa can hardly be bothered. */
const NECK: Record<Who, [number, number]> = { juno: [130, 11], milo: [260, 30], rhea: [190, 26], kai: [14, 7.4], noa: [26, 10] };
const EDGED = /^<g stroke="#fff" stroke-width="4\.500"[\s\S]*?<\/g><\/g>/;

/** A big face, on the 100 x 100 card of the app's portraits. x and y: where it looks, -1 to 1. */
class Bust {
  x = 0; y = 0; face: Face = 'calm'; open = 0;
  private vx = 0; private vy = 0;
  private blinks = 1 + Math.random() * 4;
  constructor(readonly who: Who) {}
  look(x: number, y: number, dt: number) {
    const [k, c] = NECK[this.who], n = Math.max(1, Math.ceil(dt / .012));
    for (let i = 0; i < n; i++) { const d = dt / n; this.vx += ((x - this.x) * k - this.vx * c) * d; this.vy += ((y - this.y) * k - this.vy * c) * d; this.x += this.vx * d; this.y += this.vy * d; }
    if ((this.blinks -= dt) < -.13) this.blinks = 1.6 + Math.random() * 4;
  }
  draw(body = true, t = 0): string {
    const x = clamp(this.x, -1.2, 1.2), y = clamp(this.y, -1.2, 1.2);
    return (body ? torso(this.who) : '')
      + `<g transform="translate(${(x * 3).toFixed(2)} ${(y * 1.8).toFixed(2)}) rotate(${(x * 3).toFixed(2)} 50 80)">${headArt(this.who, 'front', this.face, { dx: x * (this.who === 'kai' ? 2.6 : this.who === 'milo' ? 3.6 : 4.6), // a beard cannot slide far across a face
         dy: y * (y > 0 ? 6 : 5), bow: y * .4, blink: this.blinks < 0, open: this.open }).replace(EDGED, '')}</g>` + (body ? arms(this.who, t) : '');
  }
}

// ---- first screen: they look at you. When you keep still, they listen to each other.
{
  const box = $('walls'), walls = [...box.children] as HTMLElement[], svgs = walls.map(w => w.firstElementChild!), cast = CAST.map(([k]) => new Bust(k));
  const REST: Record<Who, Face> = { juno: 'happy', milo: 'focus', rhea: 'deadpan', kai: 'calm', noa: 'sleepy' }, MET: Record<Who, Face> = { juno: 'proud', milo: 'shock', rhea: 'suspicious', kai: 'happy', noa: 'deadpan' };
  const rise: number[] = cast.map(() => still ? 0 : 1);
  let since = 0, speaker = 2, talk = 0;
  const paint = (i: number) => { svgs[i].innerHTML = `<g transform="translate(-12 ${(-12 + rise[i] * 96).toFixed(2)})">${cast[i].draw(true, since)}</g>`; };
  cast.forEach((b, i) => { b.face = REST[b.who]; paint(i); });
  if (!still) frames.push((now, dt) => {
    since += dt;
    if (!seen(box)) return;
    const watched = now - hand.at < 2600, at = walls.map(w => w.getBoundingClientRect()), over = watched ? at.findIndex(r => hand.x >= r.left && hand.x < r.right && hand.y > r.top - r.width * .28 && hand.y < r.bottom) : -1;
    if ((talk += dt) > 3.4) { talk = 0; speaker = (speaker + 2) % cast.length; }
    cast.forEach((b, i) => {
      const r = at[i], cx = r.left + r.width / 2, cy = r.top + r.width * .08;
      let x = 0, y = .1;
      b.open = 0; b.face = REST[b.who];
      if (watched) {
        x = clamp((hand.x - cx) / (innerWidth * .32), -1.1, 1.1); y = clamp((hand.y - cy) / (innerHeight * .4), -1.1, 1.1);
        if (over === i) { b.face = MET[b.who]; if (b.who === 'rhea') { x = hand.x < cx ? .95 : -.95; y = -.2; } } // caught looking: she was not
        else if (b.who === 'rhea') b.face = 'suspicious';
        else if (b.who === 'noa' && over < 0) y = Math.max(y, .5);
      } else if (i === speaker) { b.face = b.who === 'noa' ? 'deadpan' : b.who === 'milo' ? 'calm' : b.who === 'juno' ? 'happy' : b.face; b.open = talk > .3 && talk < 2 ? .35 + .6 * Math.abs(Math.sin(talk * 9)) : 0; }
      else { const s = at[speaker], dx = s.left + s.width / 2 - cx, dy = s.top - r.top; x = clamp(dx / (r.width * 1.6), -1, 1); y = clamp(dy / (r.width * 1.4), -1, 1); }
      b.look(x, y, dt);
      const u = clamp((since - .45 - i * .09) / .8), c = 1.5; rise[i] = 1 - (1 + (c + 1) * (u - 1) ** 3 + c * (u - 1) ** 2);
      paint(i);
    });
  });
}

// ---- the acts: a big face over the horizon watches its small self. Scrolling plays the act; stop, and they finish what they were doing.
{
  const MOODS: Record<Who, [from: number, face: Face][]> = {
    juno: [[0, 'happy'], [.45, 'proud'], [.76, 'shock'], [.93, 'happy']], milo: [[0, 'focus'], [.3, 'calm'], [.72, 'proud']], rhea: [[0, 'deadpan'], [.45, 'suspicious'], [.85, 'deadpan']],
    kai: [[0, 'focus'], [.5, 'calm'], [.88, 'happy']], noa: [[0, 'sleepy'], [.35, 'deadpan'], [.62, 'sleepy'], [.86, 'deadpan']],
  };
  const acts = $('acts'), els = [...$('pin').children] as HTMLElement[], cast = CAST.map(([k]) => new Player(k)), busts = CAST.map(([k]) => new Bust(k)), at = cast.map(() => 0), up: number[] = cast.map(() => still ? 1 : 0);
  const says = els.map(e => e.querySelector<HTMLElement>('.says')!), svgs = els.map(e => e.querySelector('svg')!);
  const place = (i: number) => {
    const w = els[i].clientWidth, h = els[i].clientHeight, phone = w < 861 && h > w, line = h * (phone ? .64 : .82), big = Math.min(line * (phone ? .68 : .92) / 66, w * (phone ? 1.02 : .5) / 68), zoom = Math.min(h * (phone ? .19 : .29), w * .5) / Math.max(cast[i].tall, 190);
    return { w, h, line, big, zoom, bx: w * (phone ? .5 : .7), sx: w * (phone ? .27 : .25), sy: phone ? h * .885 : line + h * .045 };
  };
  const paint = (i: number) => {
    const { w, h, line, big, zoom, bx, sx, sy } = place(i), wall = LOOKS[cast[i].who].top, u = cast[i].t / cast[i].clip.duration;
    busts[i].face = MOODS[cast[i].who].filter(m => u >= m[0]).pop()![1];
    svgs[i].innerHTML = `<g transform="translate(${bx.toFixed(1)} ${(line + (1 - up[i]) * 70 * big).toFixed(1)}) scale(${big.toFixed(3)}) translate(-50 -73)">${busts[i].draw(false)}</g><path d="M0 ${line.toFixed(1)}H${w}V${h}H0z" fill="${wall}"/><path d="M0 ${line.toFixed(1)}H${w}" stroke="#000" stroke-width="${(big * .5).toFixed(1)}"/>${cast[i].draw(sx, sy, zoom, wall, .5)}`;
  };
  const all = () => cast.forEach((_, i) => paint(i));
  if (still) cast.forEach((p, i) => { p.t = p.clip.duration * .6; busts[i].x = -.8; busts[i].y = .7; });
  all();
  new ResizeObserver(all).observe($('pin'));
  const step = () => (acts.offsetHeight - innerHeight * .8) / cast.length;
  document.querySelectorAll<HTMLAnchorElement>('.wall').forEach((a, i) => a.onclick = e => { if (still) return; e.preventDefault(); scrollTo({ top: acts.getBoundingClientRect().top + scrollY + step() * (i + .12) }); });
  let last = 0, idle = 0;
  if (!still) frames.push((now, dt) => {
    const r = acts.getBoundingClientRect(), h = innerHeight;
    if (r.bottom < 0 || r.top > h) return;
    const pos = -r.top / step(), back = pos < last - 1e-4;
    idle = Math.abs(pos - last) > 1e-4 ? 0 : idle + dt; last = pos;
    cast.forEach((p, i) => {
      const q = pos - i, comes = i ? smooth(clamp((q + .42) / .42)) : 1, goes = i < cast.length - 1 ? smooth(clamp((q - .58) / .42)) : 0, el = els[i], hidden = comes <= 0 || goes >= 1;
      el.style.visibility = hidden ? 'hidden' : '';
      if (hidden) { if (comes <= 0) at[i] = p.t = 0; return; }
      const round = (36 * Math.min(1, (1 - comes) * 5)).toFixed(1);
      el.style.transform = `translate3d(0, ${((1 - comes) * 100 - goes * 16).toFixed(2)}%, 0) scale(${(1 - goes * .06).toFixed(4)})`;
      el.style.borderRadius = comes < 1 ? `${round}px ${round}px 0 0` : '';
      const word = smooth(clamp((q + .2) / .2));
      says[i].style.opacity = word.toFixed(3); says[i].style.transform = `translate3d(0, ${((1 - word) * 44).toFixed(1)}px, 0)`;
      const lift = clamp((q + .3) / .3) - 1; up[i] = 1 + 2.5 * lift ** 3 + 1.5 * lift ** 2;
      const want = clamp((q + .12) / .68) * p.clip.duration;
      at[i] = back ? want : Math.max(at[i], want);
      if (idle > .25 && q > -.1) at[i] = Math.min(p.clip.duration, at[i] + dt);
      p.t += (at[i] - p.t) * (1 - Math.exp(-dt * 11));
      const { w, line, big, bx, sx, zoom } = place(i), watched = now - hand.at < 1400 && hand.x > w * .45;
      const tx = watched ? hand.x : sx + p.off * zoom, ty = watched ? hand.y : line - p.tall * zoom * .5;
      busts[i].look(clamp((tx - bx) / (w * .42), -1.1, 1.1), clamp((ty - (line - big * 27)) / (h * .3), -1.1, 1), dt);
      paint(i);
    });
  });
}

// ---- all five at once
{
  const el = $('crowd'), cast = (['milo', 'rhea', 'juno', 'kai', 'noa'] as Who[]).map(k => new Player(k)), GAP = 172;
  cast.forEach((p, i) => { p.t = p.clip.duration * (still ? .6 : [.5, .1, .3, 0, .2][i]); });
  const paint = () => {
    const [w, h] = size(el), zoom = Math.max(Math.min(w / (GAP * 5 + 40), h * .86 / 253), h * .86 / 330), all = GAP * 5 * zoom, r = el.getBoundingClientRect();
    const pan = Math.max(0, all - w + 40) / 2 * (1 - 2 * smooth(clamp((innerHeight - r.top - h * .35) / (innerHeight * .95)))); // wider than a phone: scrolling walks along the line
    el.innerHTML = `<path d="M0 ${h * .82}H${w}" stroke="#d6d6d6" stroke-width="2"/>` + cast.map((p, i) => { const x = w / 2 + pan + (i - 2) * GAP * zoom; return x < -130 * zoom || x > w + 130 * zoom ? '' : p.draw(x, h * .9, zoom, '#fff'); }).join('');
  };
  paint();
  new ResizeObserver(paint).observe(el);
  let even = false, owed = 0;
  frames.push((_, dt) => {
    owed += dt;
    if (!seen(el) || (even = !even)) return; // thirty times a second will do for five at once
    dt = Math.min(.08, owed); owed = 0;
    for (const p of cast) p.t = p.t > p.clip.duration + 1.8 ? 0 : p.t + dt;
    paint();
  });
}

// ---- before the way out, five pairs of eyes over the edge
{
  const el = $('peek'), cast = CAST.map(([k]) => new Bust(k));
  cast.forEach((b, i) => { b.face = (['happy', 'calm', 'suspicious', 'calm', 'deadpan'] as Face[])[i]; b.y = .8; });
  let up = still ? 1 : 0;
  const paint = () => {
    const [w, h] = size(el), many = w < 700 ? 3 : 5, big = Math.min(h / 44, w / many / 74), list = many === 3 ? [cast[2], cast[0], cast[4]] : cast;
    el.innerHTML = list.map((b, i) => `<g transform="translate(${(w * (i + .5) / many).toFixed(1)} ${(h + big * 62 * (1 - clamp(up * 1.6 - i * .15))).toFixed(1)}) scale(${big.toFixed(3)}) translate(-50 -56)">${b.draw(false)}</g>`).join('');
  };
  paint();
  new ResizeObserver(paint).observe(el);
  if (!still) frames.push((now, dt) => {
    if (!seen(el)) return;
    const r = el.getBoundingClientRect(), watched = now - hand.at < 2600;
    up += ((r.bottom < innerHeight * .97 ? 1 : 0) - up) * (1 - Math.exp(-dt * 4));
    cast.forEach((b, i) => b.look(watched ? clamp((hand.x - (i + .5) * r.width / 5) / (innerWidth * .32), -1.1, 1.1) : (2 - i) * .25, watched ? clamp((hand.y - r.bottom) / (innerHeight * .4), -1.1, 1.1) : .8, dt));
    paint();
  });
}

if (!still) {
  // ---- the phone: straightens up as it arrives, then goes through its four screens
  const today = $('today'), phone = $('phone'), glass = [...$('glass').children] as HTMLElement[], rows = [...$('shots').children] as HTMLElement[];
  frames.push(() => {
    const r = today.getBoundingClientRect(), h = innerHeight;
    if (r.bottom < 0 || r.top > h) return;
    const come = smooth(clamp(1 - r.top / h)), pos = clamp(-r.top / (r.height - h)) * (glass.length + .15);
    phone.style.transform = `translate3d(0, ${((1 - come) * 22).toFixed(2)}%, 0) rotateX(${((1 - come) * 24).toFixed(2)}deg) rotateY(${(-9 + clamp(pos / glass.length) * 15).toFixed(2)}deg) scale(${(.86 + come * .14).toFixed(4)})`;
    glass.forEach((g, i) => {
      const comes = i ? smooth(clamp((pos - i + .3) / .3)) : 1, goes = i < glass.length - 1 ? smooth(clamp((pos - i - .7) / .3)) : 0;
      g.style.transform = `translate3d(0, ${((1 - comes) * 100 - goes * 26).toFixed(2)}%, 0)`; g.style.visibility = comes <= 0 || goes >= 1 ? 'hidden' : '';
    });
    const on = clamp(Math.floor(pos + .15), 0, rows.length - 1);
    rows.forEach((row, i) => { row.classList.toggle('on', i === on); row.style.setProperty('--p', clamp(pos + .15 - i).toFixed(3)); });
  });

  // ---- headings that light up word by word
  for (const s of document.querySelectorAll<HTMLElement>('.lit [lang]')) s.innerHTML = (s.lang === 'zh' ? [...s.textContent!] : s.textContent!.split(/(?<= )/)).map(w => `<i>${w}</i>`).join('');
  const lit = [...document.querySelectorAll<HTMLElement>('.lit [lang]')];
  frames.push(() => { for (const s of lit) {
    const r = s.getBoundingClientRect();
    if (!r.height || r.bottom < -200 || r.top > innerHeight + 200) continue;
    const u = clamp((innerHeight * .92 - r.top) / (innerHeight * .5)) * (s.children.length + 3);
    [...s.children].forEach((w, i) => { (w as HTMLElement).style.opacity = mix(.16, 1, clamp((u - i) / 3)).toFixed(2); });
  } });

  const io = new IntersectionObserver(list => { for (const e of list) if (e.isIntersecting) { e.target.classList.add('seen'); io.unobserve(e.target); } }, { rootMargin: '0px 0px -12% 0px' });
  document.querySelectorAll('.up').forEach(e => io.observe(e));

  // ---- the bar makes way going down and comes back going up
  let was = scrollY;
  addEventListener('scroll', () => { const y = scrollY; if (Math.abs(y - was) > 6) { $('top').classList.toggle('away', y > was && y > 300); was = y; } }, { passive: true });

  let before = performance.now();
  const tick = (now: number) => { const dt = Math.min(.05, (now - before) / 1000); before = now; for (const f of frames) f(now, dt); requestAnimationFrame(tick); };
  requestAnimationFrame(tick);
}
