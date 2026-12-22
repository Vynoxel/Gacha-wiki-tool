// Builds android/src/main/assets/wiki.json (characters + weapons, Vietnamese) from the genshin-db package.
// Run: cd tools && npm install && npm run wiki
const g = require('genshin-db');
const fs = require('fs');
const path = require('path');

const o = { queryLanguages: ['English'], resultLanguage: 'Vietnamese' };
const all = { ...o, resultLanguage: 'English', matchCategories: true }; // English names to query by
const ICON = 'https://enka.network/ui/';

// [[name, count], ...] summed over every stage, e.g. ascend1..6
function sumCosts(costs, times = 1) {
  const m = new Map();
  for (const stage of Object.values(costs || {}))
    for (const it of stage) m.set(it.name, (m.get(it.name) || 0) + it.count * times);
  return [...m];
}
// percent substats come as fractions (0.459), flat ones (Tinh Thông) as whole numbers
const stat = v => (v < 2 ? (v * 100).toFixed(1) + '%' : String(Math.round(v)));

const characters = g.characters('names', all).map(name => {
  const c = g.characters(name, o);
  const t = g.talents(name, o);
  const k = g.constellations(name, o);
  const s = c.stats(90);
  return {
    id: c.id, n: c.name, t: c.title, r: c.rarity, e: c.elementText, w: c.weaponText, rg: c.region,
    a: c.affiliation, b: c.birthday, k: c.constellation, d: c.description, v: c.version,
    i: ICON + c.images.filename_icon + '.png',
    st: `HP ${Math.round(s.hp)} · Tấn công ${Math.round(s.attack)} · Phòng ngự ${Math.round(s.defense)} · ${c.substatText} ${stat(s.specialized)}`,
    m: sumCosts(c.costs),
    // the 3 combat talents levelled 1 -> 10
    tm: t ? sumCosts(t.costs, 3) : [],
    sk: t ? ['combat1', 'combat2', 'combat3', 'passive1', 'passive2', 'passive3'].filter(x => t[x]).map(x => [t[x].name, t[x].description]) : [],
    cs: k ? ['c1', 'c2', 'c3', 'c4', 'c5', 'c6'].map(x => [k[x].name, k[x].description]) : [],
  };
});

const weapons = g.weapons('names', all).map(name => {
  const w = g.weapons(name, o);
  const lv = w.rarity <= 2 ? 70 : 90; // 1-2★ weapons cap at Lv.70
  const s = w.stats(lv);
  return {
    n: w.name, r: w.rarity, w: w.weaponText, d: w.description, v: w.version,
    i: ICON + w.images.filename_icon + '.png',
    st: `Tấn công gốc ${Math.round(s.attack)}` + (w.mainStatText ? ` · ${w.mainStatText} ${stat(s.specialized)}` : '') + ` (Lv.${lv})`,
    ef: w.effectName ? [w.effectName, w.r1.description] : null,
    m: sumCosts(w.costs),
  };
});

const artifacts = g.artifacts('names', all).map(name => {
  const a = g.artifacts(name, o);
  const pieces = ['flower', 'plume', 'sands', 'goblet', 'circlet'].filter(x => a[x]);
  return {
    n: a.name, r: Math.max(...a.rarityList), v: a.version,
    i: ICON + a.images['filename_' + pieces[0]] + '.png',
    st: 'Độ hiếm ' + a.rarityList.join('★, ') + '★',
    ef2: a.effect2Pc || '', ef4: a.effect4Pc || '', ef1: a.effect1Pc || '',
    pc: pieces.map(x => [a[x].relicText, a[x].name]),
  };
});

// meta teams: English names -> ids + Vietnamese names; Traveler matches either twin
const byEn = new Map(g.characters('names', all).map(n => [n, g.characters(n, { queryLanguages: ['English'] })]));
const meta = require('./meta_teams.json');
const teams = meta.teams.map(([tier, name, members]) => ({
  tier, name,
  m: members.map(en => {
    if (en === 'Traveler') return { n: 'Nhà Lữ Hành', ids: [10000005, 10000007] };
    const c = byEn.get(en);
    if (!c) throw new Error('meta_teams.json: unknown character ' + en);
    return { n: characters.find(x => x.id === c.id).n, ids: [c.id] };
  }),
}));

console.assert(artifacts.length > 50 && artifacts.every(a => a.n && a.i), 'artifact data incomplete');
console.assert(characters.length > 100 && weapons.length > 200, 'genshin-db returned too little data');
console.assert(characters.every(c => c.n && c.e && c.r), 'character missing name/element/rarity');
const out = path.join(__dirname, '../android/src/main/assets/wiki.json');
fs.writeFileSync(out, JSON.stringify({ source: 'genshin-db ' + require('genshin-db/package.json').version, characters, weapons, artifacts, metaSource: meta.source, teams }));
console.log(`${characters.length} nhân vật, ${weapons.length} vũ khí, ${artifacts.length} thánh di vật, ${teams.length} đội -> ${out} (${(fs.statSync(out).size / 1024) | 0} KB)`);
