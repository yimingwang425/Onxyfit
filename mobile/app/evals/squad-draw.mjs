/**
 * Draws squad characters to a picture, to look at them side by side with docs/img/squad.
 *   node evals/squad-draw.mjs cast out.png                    all six: front, side, back, faces
 *   node evals/squad-draw.mjs strip scenes.json out.png [8]   each scene as a row of frames
 *   node evals/squad-draw.mjs check scenes.json               no picture: scenes that break or hold a step that cannot be played
 * scenes.json: [{"name", "cast": ["milo"], "steps": [...]}], such as evals/squad-style.json. Pictures need Playwright, which is
 * not a dependency of the app: install it globally, or run this where it is.
 */
import { execSync } from 'node:child_process';
import { mkdtempSync, readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const app = join(dirname(fileURLToPath(import.meta.url)), '..'), [, , mode, ...args] = process.argv;
const out = join(mkdtempSync(join(tmpdir(), 'squad-')), 'squad.js');
const bundle = format => execSync(`"${join(app, 'node_modules/.bin/esbuild')}" --bundle --format=${format} --global-name=Squad --loader=ts --outfile="${out}" --log-level=error`,
  { cwd: join(app, 'src/app/squad'), input: "export * from './stage'; export * from './rig';" });

if (mode === 'check') {
  bundle('cjs');
  const { Clip } = createRequire(import.meta.url)(out), scenes = JSON.parse(readFileSync(args[0], 'utf8'));
  let bad = 0;
  for (const s of scenes) {
    try {
      const c = new Clip(s);
      for (let i = 0; i <= 30; i++) if (/NaN|undefined/.test(c.render(c.duration * i / 30))) throw new Error('a broken number');
      if (c.problems.length) { bad++; console.log(s.name, 'cannot play:', c.problems.join()); }
    } catch (e) { bad++; console.log(s.name, e.message); }
  }
  console.log(`${scenes.length} scenes, ${bad} with a problem`);
  process.exit(bad ? 1 : 0);
}

bundle('iife');
let chromium;
try { ({ chromium } = createRequire(import.meta.url)('playwright')); } catch { ({ chromium } = createRequire(join(execSync('npm root -g').toString().trim(), 'x.js'))('playwright')); }
const browser = await chromium.launch(), page = await browser.newPage({ viewport: { width: 1240, height: 700 }, deviceScaleFactor: 1.5 });
await page.setContent('<style>body{margin:10px;font:14px sans-serif;background:#fff}.r{display:flex;gap:4px;margin:2px 0 10px}svg{border:1px solid #e5e5e5}</style><div id=a></div>');
await page.addScriptTag({ path: out });
if (mode === 'cast') {
  await page.evaluate(() => {
    const S = window.Squad, faces = ['calm', 'happy', 'deadpan', 'strain', 'sleepy'];
    document.getElementById('a').innerHTML = Object.keys(S.LOOKS).map(k => {
      const body = yaw => `<svg width="120" height="196" viewBox="-60 -192 120 206">${S.drawBody(k, S.solve({ ...S.STAND, yaw }, S.LOOKS[k]), 'calm').sort((p, q) => p.z - q.z).map(p => p.svg).join('')}</svg>`;
      return `<b>${k}</b> ${S.LOOKS[k].top}<div class=r>${[0, 35, 90, 180].map(body).join('')}${faces.map(f => `<div style="width:130px">${S.portrait(k, f)}</div>`).join('')}</div>`;
    }).join('');
  });
} else {
  const n = +(args[2] ?? 8);
  await page.evaluate(([scenes, n]) => {
    document.getElementById('a').innerHTML = scenes.map((s, i) => {
      const c = new window.Squad.Clip(s), w = Math.floor(1200 / n) - 4;
      return `<b>${s.name}</b> ${c.duration.toFixed(1)}s ${c.problems.join()}<div class=r>${Array.from({ length: n }, (_, k) => `<svg width="${w}" height="${w * 290 / 390}" viewBox="0 0 390 290">${c.render(c.duration * (k + .5) / n).replace(/glass/g, `g${i}_${k}`)}</svg>`).join('')}</div>`;
    }).join('');
  }, [JSON.parse(readFileSync(args[0], 'utf8')), n]);
}
await page.screenshot({ path: args[mode === 'cast' ? 0 : 1], fullPage: true });
await browser.close();
