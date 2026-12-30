/** The product page at onyx-fit.app. The app itself is on the phone; build:web puts this page in front of it on the web. */
import { INTRO } from '../src/app/squad/cast';
import { LOOKS, STAND, drawBody, portrait, solve } from '../src/app/squad/rig';
import { Clip } from '../src/app/squad/stage';

/** Fill these in as they come: an empty one shows as "being prepared". ios: a TestFlight or App Store link. icp: the filing number. */
const LINKS = { ios: '', android: '', icp: '' };

type Who = keyof typeof INTRO;
type Two = [zh: string, en: string];
const $ = (id: string) => document.getElementById(id)!;
const two = ([zh, en]: Two) => `<span lang="zh">${zh}</span><span lang="en">${en}</span>`;

const CAST: [Who, Two, Two, Two][] = [
  ['juno', ['朱诺', 'Juno'], ['你一到，颁奖典礼就开始。', 'The ceremony starts when you arrive.'], ['多小的进步都要颁个奖，每次彩排都出岔子。', 'Hands out an award for every small win. Every rehearsal goes wrong.']],
  ['milo', ['米洛', 'Milo'], ['都说来撸铁。我撸了一排，铁一点反应都没有。', 'They said pump iron. I pumped. The iron stayed the same size.'], ['把每句行话都当真，一本正经照着做。', 'Takes every bit of gym talk literally, and very seriously.']],
  ['rhea', ['芮雅', 'Rhea'], ['我没在记分。现在是 4 比 3。', "I'm not keeping score. It's 4–3."], ['嘴毒，好胜，不承认在看你。', "Sharp tongue, hates losing, won't admit to watching you."]],
  ['kai', ['阿凯', 'Kai'], ['不急。杠铃会等。', 'No rush. The bar will wait.'], ['慢，稳，对自己严苛到荒唐。', 'Slow, steady, and absurdly strict with himself.']],
  ['noa', ['诺亚', 'Noa'], ['我有十一分钟。来吧。', 'I have eleven minutes. Go.'], ['永远在忙，总想少练一点，总没少成。', 'Always busy, always trying to do less, never managing to.']],
];
const PHONES: [string, Two, Two][] = [
  ['today', ['一张清单，不用想', 'One list, no thinking'], ['今天练什么、吃什么都排好了。昨天没练成，它问你要不要挪。', 'Training and meals, already worked out. Missed yesterday? It offers to move it.']],
  ['train', ['该上多重，它记得', 'It remembers the weight'], ['上次每组都做满，这次就加一点。动作不会，看演示。', 'Hit every rep last time and it goes up a little. Not sure how? Watch the demo.']],
  ['order', ['在外面吃，也有数', 'Eating out, still on track'], ['拍一张菜单，它按你今天还剩的热量和蛋白质来挑。', 'Photograph the menu and it picks by the calories and protein you have left today.']],
  ['review', ['每周一句实话', 'One honest answer a week'], ['有没有在起效，为什么，下周只抓哪一件事。', 'Whether it is working, why, and the one thing to work on next.']],
];
const VERSUS: [Two, Two][] = [
  [['问聊天 AI', 'Asking a chatbot'], ['用 OnyxFit', 'Using OnyxFit']],
  [['给你一份计划，然后靠你自己', 'Hands you a plan, then it is up to you'], ['每天带着你做，做到哪了它都知道', 'Takes you through it day by day and knows where you are']],
  [['常常要重新交代情况', 'You often start by explaining yourself again'], ['按你上次举的重量，定这次的重量', 'Sets today’s weight from what you lifted last time']],
  [['你问了，它才回答', 'Answers when you ask'], ['漏练了、吃多了，它先给改法，你点头才改', 'Missed a session or ate more? It proposes a fix, and changes nothing until you agree']],
  [['热量靠它说', 'Calories are whatever it says'], ['热量从营养数据库里算，不由 AI 随口说', 'Calories are worked out from a nutrition database, not made up by the AI']],
];

$('phones').innerHTML = PHONES.map(([id, title, text]) => `<div>${['zh', 'en'].map(l => `<img lang="${l}" src="/site/img/${id}-${l}.webp" width="600" height="1298" loading="lazy" alt="${title[l === 'zh' ? 0 : 1]}">`).join('')}<h3>${two(title)}</h3><p>${two(text)}</p></div>`).join('');
$('versus').innerHTML = VERSUS.map((row, i) => row.map(t => `<div${i ? '' : ' class="head"'}>${two(t)}</div>`).join('')).join('');
$('crowd').innerHTML = CAST.map(([k], i) => {
  const parts = drawBody(k, solve({ ...STAND, yaw: [30, 18, -14, -20, -32][i] }, LOOKS[k]), i % 2 ? 'calm' : 'happy').sort((a, b) => a.z - b.z);
  return `<g transform="translate(${70 + i * 125} 210)">${parts.map(p => p.svg).join('')}</g>`;
}).join('');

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

// ---- the stage: each of them in turn, or whoever is tapped
const svg = $('scene').firstElementChild!, still = matchMedia('(prefers-reduced-motion: reduce)').matches;
let at = 0, clip: Clip, started = 0, visible = true, chosen = false;
$('faces').innerHTML = CAST.map(([k, name]) => `<button type="button" aria-label="${name.join(' ')}">${portrait(k)}</button>`).join('');
const faces = [...$('faces').children] as HTMLButtonElement[];
const show = (i: number) => {
  at = i;
  const [k, name, line, about] = CAST[i];
  clip = new Clip({ cast: [k], steps: INTRO[k] });
  started = performance.now();
  $('stage').style.setProperty('--who', LOOKS[k].top);
  $('stage').style.setProperty('--on', k === 'milo' ? '#000' : '#fff');
  $('who').innerHTML = `<h3>${two([`“${line[0]}”`, `“${line[1]}”`])}</h3><p>${two([`${name[0]}：${about[0]}`, `${name[1]}. ${about[1]}`])}</p>`;
  faces.forEach((f, n) => f.setAttribute('aria-pressed', String(n === i)));
  svg.innerHTML = clip.render(still ? clip.duration * .6 : 0);
};
faces.forEach((f, i) => f.onclick = () => { chosen = true; show(i); });
$('scene').onclick = () => show(at);
new IntersectionObserver(e => { visible = e[e.length - 1].isIntersecting; }).observe($('scene'));
const tick = (now: number) => {
  const t = (now - started) / 1000;
  if (visible && t < clip.duration) svg.innerHTML = clip.render(t);
  else if (visible && t > clip.duration + 2.2) show(chosen ? at : (at + 1) % CAST.length); // the page goes round until somebody picks
  requestAnimationFrame(tick);
};
show(0);
if (!still) requestAnimationFrame(tick);
