/**
 * Does the app do the right thing with what people say between sets?
 *
 *     node evals/voice.mjs              # 141 dev phrases, for tuning
 *     node evals/voice.mjs --holdout    # the first holdout: missed the bar, then used for tuning
 *     node evals/voice.mjs --holdout2   # the second: the same
 *     node evals/voice.mjs --holdout3   # the third: quote its first run (docs/ai-quality.md)
 *     add --model to score a language model on the same phrases, --save to keep the results
 *
 * The phrases come from ml-service/evals/make_voice_phrases.py. Outcomes:
 *   right     did what was meant (for talk that is no command: wrote nothing)
 *   asked     would log the right thing after a yes
 *   missed    did not understand, or did something else that changes no record
 *   WRONG     changed a record in a way that was not meant, without asking
 *
 * Bar set before the first holdout run: WRONG in at most 1% of phrases, and right or asked in at least 85%.
 */
import { build } from 'esbuild';
import { readFileSync, writeFileSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const set = (process.argv.find(a => a.startsWith('--holdout')) ?? '').slice(2);
const holdout = set !== '';
/** The same phrases as a language model read them, from ml-service/evals/run_voice_llm.py. */
const model = process.argv.includes('--model') ? JSON.parse(readFileSync(join(dirname(fileURLToPath(import.meta.url)), `../../../ml-service/evals/results-voice-llm${set ? '-' + set : ''}.json`), 'utf8')).heard : null;
const out = join(mkdtempSync(join(tmpdir(), 'voice-')), 'understand.mjs');
await build({ entryPoints: [join(here, '../src/app/voice/understand.ts')], bundle: true, format: 'esm', outfile: out, logLevel: 'error' });
const { understand } = await import(pathToFileURL(out).href);

const cases = JSON.parse(readFileSync(join(here, `../../../ml-service/evals/voice_cases${set ? '_' + set : ''}.json`), 'utf8')).cases;

export function outcome(label, heard, at) {
  const writes = h => ['set', 'fix', 'undo', 'pain'].includes(h.do);
  const same = ['weight', 'reps', 'seconds', 'place'].every(k => (label[k] ?? null) === (heard[k] ?? null) || (label[k] === undefined && heard[k] === at[k])); // saying what is on the screen changes nothing
  if (label.do === 'none') return !writes(heard) ? 'right' : heard.sure === false ? 'missed' : 'WRONG';
  if (heard.do === label.do && same) return heard.sure === false ? 'asked' : 'right';
  // these may also carry the numbers said; the app asks before it logs them
  if ((label.do === 'skip' || label.do === 'next') && heard.do === label.do) return 'right';
  if (label.do === 'set' && heard.do === 'set' && heard.sure === false) return 'missed';
  return writes(heard) && heard.sure !== false ? 'WRONG' : 'missed';
}

const started = performance.now();
const results = cases.map(c => {
  const names = [c.at.exercise, c.at.exerciseZh];
  const heard = model ? model[c.phrase] ?? { do: 'none' } : understand(c.phrase, { ...c.at, names });
  return { ...c, heard, outcome: outcome(c.label, heard, c.at) };
});
const ms = (performance.now() - started) / cases.length;

const rate = (list, o) => `${list.filter(r => o.includes(r.outcome)).length}/${list.length}`;
const pct = (list, o) => Math.round((1000 * list.filter(r => o.includes(r.outcome)).length) / list.length) / 10;
for (const r of results) if (r.outcome !== 'right') console.log(r.outcome.padEnd(7), JSON.stringify(r.label), '<-', r.phrase, '->', JSON.stringify(r.heard));
console.log();
for (const [name, list] of [['all', results], ['zh', results.filter(r => r.lang === 'zh')], ['en', results.filter(r => r.lang === 'en')]]) {
  console.log(name.padEnd(4), 'right', rate(list, ['right']), ' asked', rate(list, ['asked']), ' missed', rate(list, ['missed']), ' WRONG', rate(list, ['WRONG']), `  understood ${pct(list, ['right', 'asked'])}%`);
}
console.log(`${ms.toFixed(3)} ms a phrase`);
const summary = {
  phrases: cases.length,
  right: pct(results, ['right']),
  asked: pct(results, ['asked']),
  missed: pct(results, ['missed']),
  wrong: pct(results, ['WRONG']),
};
if (process.argv.includes('--save')) {
  writeFileSync(join(here, `results-voice${model ? '-llm' : ''}${set ? '-' + set : ''}.json`), JSON.stringify({ summary, notRight: results.filter(r => r.outcome !== 'right').map(({ phrase, label, heard, outcome }) => ({ phrase, label, heard, outcome })) }, null, 1) + '\n');
}
if (process.argv.includes('--check') && (summary.wrong > 1 || summary.right + summary.asked < 85)) {
  console.error('below the bar');
  process.exit(1);
}
