// Builds android/src/main/assets/wiki.json (characters + weapons, Vietnamese) from the genshin-db package.
// Run: cd tools && npm install && npm run wiki
const g = require('genshin-db');
const fs = require('fs');
const path = require('path');

const o = { queryLanguages: ['English'], resultLanguage: 'Vietnamese' };
const all = { ...o, resultLanguage: 'English', matchCategories: true }; // English names to query by
const ICON = 'https://enka.network/ui/';
// recommended builds snapshot from fetch_builds.js (optional)
const builds = fs.existsSync(path.join(__dirname, 'builds.json')) ? require('./builds.json') : { source: '', characters: {} };
const slug = s => s.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');
const pickBuild = b => b && {
  a: b.artifacts || [], ms: b.main_stats || {}, ss: b.sub_stats || [],
  w: (b.weapons || []).slice(0, 5), tp: b.talent_priority || [],
};
const TRAVELER_EL = { anemo: 'Phong', geo: 'Nham', electro: 'Lôi', dendro: 'Thảo', hydro: 'Thủy', pyro: 'Hỏa', cryo: 'Băng' };

// [[name, count], ...] summed over every stage, e.g. ascend1..6
const matIcon = {}; // material name -> icon url
function sumCosts(costs, times = 1) {
  const m = new Map();
  for (const stage of Object.values(costs || {}))
    for (const it of stage) {
      m.set(it.name, (m.get(it.name) || 0) + it.count * times);
      matIcon[it.name] = 'https://gi.yatta.moe/assets/UI/UI_ItemIcon_' + it.id + '.png'; // enka lacks the newest materials
    }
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
    // Traveler: one build per element; everyone else: one build
    bd: name === 'Aether' || name === 'Lumine'
      ? Object.entries(TRAVELER_EL).filter(([e]) => builds.characters['traveler_' + e]).map(([e, vn]) => ['Nhà Lữ Hành ' + vn, pickBuild(builds.characters['traveler_' + e].build)])
      : builds.characters[slug(name)] ? [['', pickBuild(builds.characters[slug(name)].build)]] : [],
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

// per-character teams (builds.json): listed on the character page and added to the optimizer as tier "A",
// with that character moved first so Teams.suggest treats it as the core
const TRAVELER = { n: 'Nhà Lữ Hành', ids: [10000005, 10000007] };
const member = en => {
  if (/^(Traveler|Nhà Lữ Hành)/.test(en)) return TRAVELER;
  const c = byEn.get(en) || characters.find(x => x.n === en); // the API sometimes sends Vietnamese names
  return c ? { n: characters.find(x => x.id === c.id).n, ids: [c.id] } : null;
};
const teamKey = m => m.map(x => x.ids[0]).sort().join();
const seen = new Set(teams.map(t => teamKey(t.m)));
let skipped = 0;
for (const en of [...byEn.keys(), ...Object.keys(TRAVELER_EL).map(e => 'traveler_' + e)]) {
  const entry = builds.characters[en.startsWith('traveler_') ? en : slug(en)];
  if (!entry || !entry.teams) continue;
  const core = en.startsWith('traveler_') ? TRAVELER : member(en);
  const owners = core === TRAVELER ? characters.filter(c => TRAVELER.ids.includes(c.id)) : characters.filter(c => c.id === core.ids[0]);
  for (const t of entry.teams) {
    const m = t.characters.map(member);
    const at = m.findIndex(x => x && x.ids[0] === core.ids[0]);
    if (m.includes(null) || m.length !== 4 || at < 0) { skipped++; continue; }
    m.unshift(m.splice(at, 1)[0]);
    if (/[\u3040-\u30ff\u3400-\u9fff]/.test(t.name)) t.name = 'Đội ' + m[0].n + ' · ' + m.slice(1).map(x => x.n).join(', '); // API left some names in Chinese/Japanese
    for (const o of owners) (o.tt ||= []).push([t.name, m.map(x => x.n)]);
    if (!seen.has(teamKey(m))) { seen.add(teamKey(m)); teams.push({ tier: 'A', name: t.name, m }); }
  }
}
if (skipped) console.warn('build_wiki: skipped ' + skipped + ' builds.json teams (unknown member or core not in team)');

// 2-piece "any set with X" entries arrive in English or as raw slugs; name them in Vietnamese
const SET_VN = {
  'ATK +18% set': 'Tấn Công +18%', 'Elemental Mastery +80 set': 'Tinh Thông Nguyên Tố +80',
  'Energy Recharge +20% set': 'Hiệu Quả Nạp Nguyên Tố +20%', 'HP +20% set': 'HP +20%', 'Tăng Trị Liệu': 'Tăng Trị Liệu +15%',
  'Anemo DMG Bonus +15% set': 'Tăng ST Nguyên Tố Phong +15%', 'and_15_anemo_dmg_set': 'Tăng ST Nguyên Tố Phong +15%',
  'Tăng ST Nguyên Tố Thủy +15% set': 'Tăng ST Nguyên Tố Thủy +15%', '15_cryo_dmg_set': 'Tăng ST Nguyên Tố Băng +15%',
  'Physical DMG +25% set': 'ST Vật Lý +25%', 'and5_physical_dmg_set': 'ST Vật Lý +25%', '30_def_set': 'Phòng Ngự +30%',
};
const setNames = new Set(artifacts.map(a => a.n));
for (const c of characters) for (const [, b] of c.bd) b.a = b.a.map(opt => opt.map(n => {
  if (setNames.has(n)) return n;
  if (!SET_VN[n]) console.warn('build_wiki: unknown artifact option "' + n + '" (' + c.n + '), add it to SET_VN');
  return 'bộ bất kỳ có ' + (SET_VN[n] || n);
}));

// artifact -> characters whose top recommendation uses it
for (const c of characters) for (const [, b] of c.bd) for (const set of (b.a[0] || [])) {
  const a = artifacts.find(x => x.n === set);
  if (a && !(a.who ||= []).includes(c.n)) a.who.push(c.n);
}

console.assert(artifacts.length > 50 && artifacts.every(a => a.n && a.i), 'artifact data incomplete');
console.assert(characters.length > 100 && weapons.length > 200, 'genshin-db returned too little data');
console.assert(characters.every(c => c.n && c.e && c.r), 'character missing name/element/rarity');
const out = path.join(__dirname, '../android/src/main/assets/wiki.json');
fs.writeFileSync(out, JSON.stringify({ source: 'genshin-db ' + require('genshin-db/package.json').version, characters, weapons, artifacts, metaSource: meta.source, teams, buildSource: builds.source, matIcon }));
console.log(`${characters.length} nhân vật, ${weapons.length} vũ khí, ${artifacts.length} thánh di vật, ${teams.length} đội -> ${out} (${(fs.statSync(out).size / 1024) | 0} KB)`);
