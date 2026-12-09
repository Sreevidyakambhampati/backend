// Loads ALL of the admin frontend's mock data into the running backend, with sample pictures.
//   node scripts/import-demo-data.mjs            (from backend/, stack running, reads backend/.env)
//
// 1. Draws labelled SAMPLE illustrations (scripts/demo-images/SampleImages.java, needs the JDK).
// 2. Signs in as the bootstrap super admin (password + TOTP from data/dev-admin-totp.txt).
// 3. Uploads every picture through POST /admin/uploads (the real upload pipeline) and sets it on
//    profile, journey, services, events, updates, gallery — exactly as an editor would in the dashboard.
// 4. Creates the demo team members (invited) through the API.
// 5. Writes the demo enquiries, social accounts and social posts (with their past timestamps and
//    per-platform results) straight into MySQL, because the API rightly does not let clients forge those.
// Safe to run again: pictures are re-used, rows are upserted. All of it is FICTIONAL sample data.
import { readFileSync, writeFileSync, existsSync, mkdirSync } from 'node:fs';
import { execFileSync, spawnSync } from 'node:child_process';
import { pathToFileURL, fileURLToPath } from 'node:url';
import { dirname, join, resolve } from 'node:path';

const BACKEND = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const ROOT = resolve(BACKEND, '..');
process.chdir(BACKEND);
const env = Object.fromEntries(readFileSync('.env', 'utf8').split(/\r?\n/).filter((l) => /^[A-Z_]+=/.test(l))
  .map((l) => { const i = l.indexOf('='); return [l.slice(0, i), l.slice(i + 1).replace(/^"|"$/g, '')]; }));
const API = process.env.API || `http://localhost:${env.GATEWAY_PORT || 9080}/api/v1`;
const OUT = join(BACKEND, 'data', 'demo-images');
const MANIFEST = join(OUT, 'uploaded.json');
mkdirSync(OUT, { recursive: true });

const seed = JSON.parse(readFileSync(join(ROOT, 'admin/src/data/seed.json'), 'utf8'));
const { buildAdminSeed } = await import(pathToFileURL(join(ROOT, 'admin/src/data/adminSeed.js')).href);
const demo = buildAdminSeed();
const log = (...a) => console.log(...a);

/* ---------- 1. pictures ---------- */
const clean = (s = '') => String(s).replace(/[\t\r\n]+/g, ' ');
const specs = [
  ['profile-portrait', 'portrait', 'person', 'Profile', '', ''],
  ['profile-cover', 'cover', 'scene', 'Public Meetings', '', ''],
  ['about-background', 'photo', 'warm person', 'Personal', '', ''],
  ['about-legacy', 'photo', 'dark person', 'Personal', '', ''],
  ['about-journey', 'photo', 'scene', 'Public Meetings', '', ''],
  ...seed.journey.map((j) => [`journey-${j.id}`, 'photo', j.tone || 'scene', j.category, j.title, '']),
  ...seed.services.map((s) => [`service-${s.id}`, 'photo', s.tone || 'scene', s.category, s.title, '']),
  ...seed.events.map((e) => [`event-${e.id}`, 'poster', e.tone || 'scene', e.category, e.title, [e.date, e.startTime, [e.venue, e.city].filter(Boolean).join(', ')].filter(Boolean).join(' | ')]),
  ...seed.updates.map((u) => [`update-${u.id}`, 'photo', u.tone || 'scene', u.category, u.title, '']),
  ...seed.gallery.map((g) => [`gallery-${g.id}`, 'photo', g.tone || 'scene', g.category, g.title, '']),
  ...demo.socialPosts.map((p) => [`post-${p.id}`, 'photo', p.mediaTone || 'scene', 'Public Meetings', '', '']),
];
const specFile = join(OUT, 'spec.tsv');
writeFileSync(specFile, specs.map((s) => s.map(clean).join('\t')).join('\n'), 'utf8');
const java = env.JAVA_HOME ? join(env.JAVA_HOME, 'bin', 'java') : existsSync('C:/Program Files/Java/jdk-17/bin/java.exe') ? 'C:/Program Files/Java/jdk-17/bin/java.exe' : 'java';
log(execFileSync(java, ['-Djava.awt.headless=true', join(BACKEND, 'scripts/demo-images/SampleImages.java'), specFile, OUT]).toString().trim());

/* ---------- 2. sign in ---------- */
let token = '';
async function api(method, path, body) {
  const headers = token ? { Authorization: `Bearer ${token}` } : {};
  let payload = body;
  if (body && !(body instanceof FormData)) { headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body); }
  const res = await fetch(API + path, { method, headers, body: payload });
  const text = await res.text();
  const data = text ? (() => { try { return JSON.parse(text); } catch { return text; } })() : null;
  if (!res.ok) throw new Error(`${method} ${path} -> ${res.status} ${data?.message || text}`);
  return data;
}
const login = await api('POST', '/auth/login', { email: env.BOOTSTRAP_ADMIN_EMAIL, password: env.BOOTSTRAP_ADMIN_PASSWORD });
const totp = execFileSync(process.execPath, ['scripts/totp.mjs', readFileSync('data/dev-admin-totp.txt', 'utf8').trim()]).toString().trim();
const verified = await api('POST', '/auth/mfa/verify', { mfaToken: login.mfaToken, code: totp });
token = verified.accessToken;
const me = verified.user;
log(`signed in as ${me.name} (${me.role})`);

/* ---------- 3. upload & attach pictures ---------- */
const uploaded = existsSync(MANIFEST) ? JSON.parse(readFileSync(MANIFEST, 'utf8')) : {};
async function stillServed(url) { try { return (await fetch(url, { method: 'HEAD' })).ok; } catch { return false; } }
for (const [key] of specs) {
  if (uploaded[key] && await stillServed(uploaded[key])) continue;
  const fd = new FormData();
  fd.append('file', new Blob([readFileSync(join(OUT, `${key}.jpg`))], { type: 'image/jpeg' }), `${key}.jpg`);
  uploaded[key] = (await api('POST', '/admin/uploads', fd)).url;
}
writeFileSync(MANIFEST, JSON.stringify(uploaded, null, 2));
log(`pictures uploaded: ${Object.keys(uploaded).length}`);

const profile = await api('GET', '/admin/profile');
await api('PUT', '/admin/profile', {
  portraitUrl: uploaded['profile-portrait'], coverUrl: uploaded['profile-cover'],
  about: { ...(profile.about || {}), backgroundImage: uploaded['about-background'], legacyImage: uploaded['about-legacy'], journeyImage: uploaded['about-journey'] },
});
const attach = async (path, items, prefix, field) => {
  let n = 0;
  const existing = new Set((await api('GET', path)).map((x) => x.id));
  for (const it of items) {
    if (!existing.has(it.id)) { log(`  ! ${path}/${it.id} is not in the database (deleted?) — skipped`); continue; }
    await api('PUT', `${path}/${it.id}`, { [field]: uploaded[`${prefix}-${it.id}`] });
    n++;
  }
  log(`  ${path}: ${n} pictures set`);
};
await attach('/admin/journey', seed.journey, 'journey', 'imageUrl');
await attach('/admin/services', seed.services, 'service', 'imageUrl');
await attach('/admin/events', seed.events, 'event', 'posterUrl');
await attach('/admin/updates', seed.updates, 'update', 'imageUrl');
await attach('/admin/gallery', seed.gallery, 'gallery', 'url');

/* ---------- 4. team members ---------- */
const users = await api('GET', '/admin/users');
const idMap = {};
for (const a of demo.admins) {
  if (a.email === 'demo@ashakiran.local') { idMap[a.id] = me.id; continue; } // the demo account = the real super admin
  let u = users.find((x) => x.email.toLowerCase() === a.email.toLowerCase());
  if (!u) u = (await api('POST', '/admin/users', { name: a.name, email: a.email, role: a.role })).user || null;
  if (!u) u = (await api('GET', '/admin/users')).find((x) => x.email.toLowerCase() === a.email.toLowerCase());
  idMap[a.id] = u.id;
}
log(`team members: ${Object.keys(idMap).length} (new ones are "invited"; sign-in links are in the auth-service log)`);

/* ---------- 5. enquiries & social (SQL) ---------- */
const q = (v) => (v === null || v === undefined ? 'NULL' : `'${String(v).replace(/\\/g, '\\\\').replace(/'/g, "\\'")}'`);
const dt = (iso) => (iso ? q(new Date(iso).toISOString().replace('T', ' ').replace('Z', '')) : 'NULL');
const js = (v) => `CAST(${q(JSON.stringify(v ?? null))} AS JSON)`;
const sql = [];

sql.push('USE ak_engagement;');
for (const e of demo.enquiries) {
  const notes = (e.notes || []).map((n) => ({ ...n, author: n.author }));
  sql.push(`REPLACE INTO enquiries (id, ref, name, mobile, email, district, purpose, subject, message, status, assigned_to, priority, attachment_name, attachment_path, source, notes, activity, created_at, updated_at) VALUES (${[
    q(e.id), q(e.ref), q(e.name), q(e.mobile), q(e.email), q(e.district), q(e.purpose), q(e.subject), q(e.message), q(e.status),
    q(e.assignedTo ? idMap[e.assignedTo] || '' : ''), q(e.priority || 'normal'), q(e.attachmentName || ''), "''", q('website'),
    js(notes), js(e.activity || []), dt(e.createdAt), dt(e.updatedAt),
  ].join(', ')});`);
}

sql.push('USE ak_social;');
for (const a of demo.socialAccounts) {
  sql.push(`UPDATE social_accounts SET status = ${q(a.status)}, connected_at = ${a.status === 'not_connected' ? 'NULL' : 'NOW(6)'}, updated_at = NOW(6) WHERE id = ${q(a.id)};`);
}
for (const p of demo.socialPosts) {
  sql.push(`REPLACE INTO social_posts (id, caption, hashtags, location, link, media_url, media_tone, ratio, platforms, custom, results, status, created_by, scheduled_at, sent_at, created_at, updated_at) VALUES (${[
    q(p.id), q(p.caption), q(p.hashtags || ''), q(p.location || ''), q(p.link || ''), q(uploaded[`post-${p.id}`]), q(p.mediaTone || 'scene'), q(p.ratio || '1:1'),
    js(p.platforms), js(p.custom || {}), js(p.results || {}), q(p.status), q(p.createdBy || ''), dt(p.scheduledAt), dt(p.sentAt), dt(p.createdAt), dt(p.sentAt || p.createdAt),
  ].join(', ')});`);
}

const container = process.env.MYSQL_CONTAINER || 'backend-mysql-1';
const r = spawnSync('docker', ['exec', '-i', '-e', `MYSQL_PWD=${env.MYSQL_ROOT_PASSWORD}`, container, 'mysql', '-uroot', '--default-character-set=utf8mb4'], { input: sql.join('\n'), encoding: 'utf8' });
if (r.status !== 0) { console.error(r.stderr || r.stdout); process.exit(1); }
log(`enquiries: ${demo.enquiries.length}, social accounts: ${demo.socialAccounts.length}, social posts: ${demo.socialPosts.length} written`);

/* ---------- check what the public website now receives ---------- */
token = '';
const site = await api('GET', '/public/site');
const pics = [site.profile.portraitUrl, site.profile.about?.backgroundImage, site.profile.about?.legacyImage, site.profile.about?.journeyImage, ...site.journey.map((x) => x.imageUrl), ...site.services.map((x) => x.imageUrl), ...site.events.map((x) => x.posterUrl), ...site.updates.map((x) => x.imageUrl), ...site.gallery.map((x) => x.url)];
const broken = [];
for (const u of pics) if (!u || !(await stillServed(u))) broken.push(u || '(empty)');
log(`public site: ${site.events.length} events, ${site.updates.length} updates, ${site.gallery.length} gallery items, ${pics.length - broken.length}/${pics.length} pictures served`);
if (broken.length) { console.error('missing pictures:', broken); process.exit(1); }
log('done — all of this is FICTIONAL sample data; replace it before launch.');
