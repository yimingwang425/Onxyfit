/** Puts the product page in front of the app, for the web only: `npm run build:web`. The phone apps are built from the app alone. */
import { cpSync, mkdirSync, renameSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildSync } from 'esbuild';

const site = dirname(fileURLToPath(import.meta.url)), www = join(site, '../www');
buildSync({ entryPoints: [join(site, 'site.ts')], outfile: join(www, 'site/site.js'), bundle: true, minify: true, target: 'es2020', logLevel: 'warning' });
renameSync(join(www, 'index.html'), join(www, 'app.html'));
mkdirSync(join(www, 'site'), { recursive: true });
for (const dir of ['img', 'font']) cpSync(join(site, dir), join(www, 'site', dir), { recursive: true });
cpSync(join(site, 'index.html'), join(www, 'index.html'));
