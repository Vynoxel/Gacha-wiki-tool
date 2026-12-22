// Snapshots recommended builds (artifacts, main/sub stats, weapons, talents) and teams from the public
// genshin-builds.com JSON API into tools/builds.json, which build_wiki.js merges in.
// Run: npm run builds   (slow on purpose: the API allows ~10-30 requests/minute)
const g = require('genshin-db');
const fs = require('fs');
const path = require('path');

const API = 'https://genshin-builds.com/api/genshin/character?lang=vietnamese&id=';
const UA = { 'User-Agent': 'GachaWikiTool/1.0 (build-time snapshot)' };
const sleep = ms => new Promise(r => setTimeout(r, ms));
const slug = s => s.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');

async function get(id) {
  for (let attempt = 0; attempt < 5; attempt++) {
    const r = await fetch(API + id, { headers: UA });
    if (r.status === 404) return null;
    if (r.status === 429) { await sleep(20000 * (attempt + 1)); continue; }
    if (!r.ok) throw new Error(id + ': HTTP ' + r.status);
    return r.json();
  }
  throw new Error(id + ': still rate-limited');
}

(async () => {
  const names = g.characters('names', { matchCategories: true, resultLanguage: 'English' });
  const travelers = ['anemo', 'geo', 'electro', 'dendro', 'hydro', 'pyro', 'cryo'].map(e => 'traveler_' + e);
  const out = {};
  for (const id of [...names.filter(n => n !== 'Aether' && n !== 'Lumine').map(slug), ...travelers]) {
    const d = await get(id);
    if (d && d.build) out[id] = { name: d.name, build: d.build, teams: d.teams || [] };
    process.stdout.write((d ? '.' : 'x(' + id + ')') + ' ');
    await sleep(3000);
  }
  if (Object.keys(out).length < 100) throw new Error('only ' + Object.keys(out).length + ' builds, not saving');
  const file = path.join(__dirname, 'builds.json');
  fs.writeFileSync(file, JSON.stringify({ source: 'genshin-builds.com (' + new Date().toISOString().slice(0, 10) + ')', characters: out }, null, 1));
  console.log('\n' + Object.keys(out).length + ' builds -> ' + file);
})();
