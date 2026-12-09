// End-to-end check of the running stack, through the gateway (like the browser apps).
// Usage: node scripts/e2e.mjs      (reads BOOTSTRAP_ADMIN_* from backend/.env)
// Creates a clearly-labelled test event and test appointments, then removes the event.
import { createHmac } from 'node:crypto';
import { readFileSync, writeFileSync, existsSync } from 'node:fs';

const env = Object.fromEntries(readFileSync(new URL('../.env', import.meta.url), 'utf8')
  .split(/\r?\n/).filter((l) => /^[A-Z_]+=/.test(l)).map((l) => { const i = l.indexOf('='); return [l.slice(0, i), l.slice(i + 1).replace(/^"|"$/g, '')]; }));
const BASE = process.env.API || `http://localhost:${env.GATEWAY_PORT || 9080}/api/v1`;
const DIRECT = { content: 'http://localhost:9082', engagement: 'http://localhost:9083' };

let pass = 0, fail = 0;
const ok = (cond, label, extra = '') => { cond ? pass++ : fail++; console.log(`${cond ? 'PASS' : 'FAIL'}  ${label}${extra ? '  — ' + extra : ''}`); };

let token = '';
async function api(method, path, body, opts = {}) {
  const headers = { ...(opts.headers || {}) };
  if (token && !opts.anon) headers.Authorization = `Bearer ${token}`;
  let payload = body;
  if (body && !(body instanceof FormData)) { headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body); }
  const res = await fetch((opts.base || BASE) + path, { method, headers, body: payload });
  const text = await res.text();
  let data; try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  return { status: res.status, data, headers: res.headers };
}

function totp(secret, offset = 0) {
  const A = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  let bits = ''; for (const c of secret.toUpperCase().replace(/[^A-Z2-7]/g, '')) bits += A.indexOf(c).toString(2).padStart(5, '0');
  const key = Buffer.from(bits.match(/.{8}/g).map((b) => parseInt(b, 2)));
  const msg = Buffer.alloc(8); msg.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30000) + offset));
  const h = createHmac('sha1', key).update(msg).digest(); const o = h[h.length - 1] & 15;
  return ((h.readUInt32BE(o) & 0x7fffffff) % 1_000_000).toString().padStart(6, '0');
}

const ym = (d) => d.toISOString().slice(0, 7);
const addMonths = (d, n) => new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + n, 1));
const run = String(Math.floor(Math.random() * 9000) + 1000); // unique mobiles per run
const mob = (n) => '9' + run + String(n).padStart(5, '0');
// Booking calls go straight to engagement-service (localhost only) so each fake client IP counts separately;
// through the gateway the limiter correctly ignores forged X-Forwarded-For values (checked at the end).
const BOOK = { anon: true, base: 'http://localhost:9083' };
const fakeIp = () => `203.0.113.${Math.floor(Math.random() * 250) + 1}`; // documentation range

async function main() {
  // ---- health + security boundaries
  ok((await api('GET', '/public/site')).status === 200, 'public site content via gateway');
  ok((await api('GET', '/admin/events')).status === 401, 'admin API without token is 401');
  ok([401, 404].includes((await api('GET', '/internal/events/days?from=2026-01-01&to=2026-01-31')).status), 'internal endpoints are not exposed by the gateway');
  ok((await api('GET', '/internal/events/days?from=2026-01-01&to=2026-01-31', null, { base: DIRECT.content })).status === 403, 'internal endpoint rejects calls without the internal token');
  ok((await api('GET', '/internal/events/days?from=2026-01-01&to=2026-01-31', null, { base: DIRECT.content, headers: { 'X-Internal-Token': env.INTERNAL_TOKEN } })).status === 200, 'internal endpoint accepts the service token');

  // ---- login + TOTP
  const bad = await api('POST', '/auth/login', { email: env.BOOTSTRAP_ADMIN_EMAIL, password: 'wrong-password-1' });
  ok(bad.status === 401, 'wrong password rejected', bad.data?.message);
  const login = await api('POST', '/auth/login', { email: env.BOOTSTRAP_ADMIN_EMAIL, password: env.BOOTSTRAP_ADMIN_PASSWORD });
  const secretFile = new URL('../data/dev-admin-totp.txt', import.meta.url);
  let secret = '';
  const mfaOn = (await api('GET', '/auth/config')).data?.mfaEnabled === true;
  if (!mfaOn) {
    ok(login.status === 200 && login.data?.accessToken && !login.data?.mfaRequired, 'admin MFA off: email + password signs in directly');
    token = login.data.accessToken;
    ok((await api('POST', '/auth/mfa/verify', { mfaToken: 'x', code: '123456' })).status === 400, 'MFA endpoint refuses while MFA is off');
  } else {
    ok(login.status === 200 && login.data?.mfaRequired, 'password accepted, second factor required');
    secret = login.data?.mfaSetup?.secret || process.env.TOTP_SECRET || (existsSync(secretFile) ? readFileSync(secretFile, 'utf8').trim() : '');
    if (!secret) throw new Error('Two-factor is already set up. Run with TOTP_SECRET=<secret> to continue.');
    const wrong = await api('POST', '/auth/mfa/verify', { mfaToken: login.data.mfaToken, code: '000000' });
    ok(wrong.status === 401, 'wrong TOTP code rejected');
    let ver = await api('POST', '/auth/mfa/verify', { mfaToken: login.data.mfaToken, code: totp(secret) });
    if (ver.status === 401) { // this code was already used (replay protection) - wait for the next 30 s step
      await new Promise((r) => setTimeout(r, (30 - (Math.floor(Date.now() / 1000) % 30) + 1) * 1000));
      ver = await api('POST', '/auth/mfa/verify', { mfaToken: login.data.mfaToken, code: totp(secret) });
    }
    ok(ver.status === 200 && ver.data?.accessToken, 'TOTP accepted, access token issued', ver.data?.message);
    token = ver.data.accessToken;
    const mfaTokenAsAccess = await api('GET', '/admin/events', null, { headers: { Authorization: `Bearer ${login.data.mfaToken}` }, anon: true });
    ok(mfaTokenAsAccess.status === 401, 'half-signed-in (MFA) token cannot call admin APIs');
  }
  // forged / tampered tokens are refused
  ok((await api('GET', '/admin/events', null, { headers: { Authorization: `Bearer ${token.slice(0, -4)}AAAA` }, anon: true })).status === 401, 'tampered access token rejected');
  // image upload: real image accepted, disguised file refused
  const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');
  const upFd = new FormData(); upFd.append('file', new Blob([png], { type: 'image/png' }), 'pixel.png');
  const up = await api('POST', '/admin/uploads', upFd);
  ok(up.status === 201 && /\/[a-z0-9]{12}\.png$/.test(up.data?.url) && up.data?.path && up.data?.id, 'image upload stored with random name + metadata', up.data?.url);
  const fd2 = new FormData(); fd2.append('file', new Blob([Buffer.from('<?php echo 1; ?>' + ' '.repeat(40))], { type: 'image/png' }), 'evil.php.png');
  ok((await api('POST', '/admin/uploads', fd2)).status === 400, 'non-image disguised as PNG refused');
  const fd3 = new FormData(); fd3.append('file', new Blob([png], { type: 'image/png' }), 'x.png');
  ok((await api('POST', '/admin/uploads', fd3, { anon: true })).status === 401, 'anonymous upload refused');
  ok((await api('GET', '/auth/me')).data?.role === 'super_admin', '/auth/me returns the super admin');

  // remove leftovers from an interrupted earlier run
  for (const e of (await api('GET', '/admin/events')).data || []) if (/^E2E TEST/.test(e.title)) await api('DELETE', `/admin/events/${e.id}`);

  // ---- find two bookable days
  const today = new Date();
  let days = [];
  for (let i = 0; i < 3 && days.filter((d) => d.status === 'available').length < 2; i++) {
    const r = await api('GET', `/public/appointments/availability?month=${ym(addMonths(today, i))}`, null, { anon: true });
    days = days.concat(r.data?.days || []);
  }
  const avail = days.filter((d) => d.status === 'available');
  ok(avail.length >= 2, 'availability calendar returns open days', `${avail.length} open`);
  const programmeDay = avail[0].date, bookDay = avail[1].date;

  // ---- publish a programme on programmeDay -> appointments blocked
  const ev = await api('POST', '/admin/events', {
    title: 'E2E TEST programme (delete me)', category: 'Public Meeting', status: 'published', date: programmeDay,
    startTime: '10:00', endTime: '12:00', venue: 'Test venue', city: 'Test city', description: 'Automated test data.',
  });
  ok(ev.status === 201, 'admin publishes a programme', ev.data?.message);
  const slotsOnProg = await api('GET', `/public/appointments/slots?date=${programmeDay}`, null, { anon: true });
  ok(slotsOnProg.data?.status === 'programme', 'programme day shows as blocked', slotsOnProg.data?.reason);
  const ip = fakeIp();
  const person = (n, mobile) => ({ name: `Test Visitor ${n}`, mobile, email: '', district: 'Test', purpose: 'Personal grievance', notes: 'E2E test', 'bot-field': '' });
  const blocked = await api('POST', '/public/appointments', { ...person('A', mob(1)), date: programmeDay, slot: '10:00' }, { ...BOOK, headers: { 'X-Forwarded-For': ip } });
  ok(blocked.status >= 400 && blocked.status < 500, 'booking on a programme day is refused', `${blocked.status} ${blocked.data?.message}`);

  // ---- capacity, duplicate, lookup, cancel
  const slotInfo = await api('GET', `/public/appointments/slots?date=${bookDay}`, null, { anon: true });
  const slot = [...slotInfo.data.slots].sort((a, b) => b.remaining - a.remaining)[0]?.time; // emptiest slot
  const cap = slotInfo.data.slots.find((s) => s.time === slot)?.remaining ?? 0;
  const refs = [];
  for (let i = 0; i < cap; i++) {
    const r = await api('POST', '/public/appointments', { ...person(i, mob(100 + i)), date: bookDay, slot }, { ...BOOK, headers: { 'X-Forwarded-For': fakeIp() } });
    ok(r.status === 201 && /^APT-/.test(r.data?.reference), `booking ${i + 1}/${cap} in ${bookDay} ${slot}`, r.data?.reference || r.data?.message);
    refs.push(r.data?.reference);
  }
  const full = await api('POST', '/public/appointments', { ...person('Z', mob(999)), date: bookDay, slot }, { ...BOOK, headers: { 'X-Forwarded-For': fakeIp() } });
  ok(full.status === 409, 'slot full once capacity is reached', full.data?.message);
  const dup = await api('POST', '/public/appointments', { ...person(0, mob(100)), date: bookDay, slot: slotInfo.data.slots.filter((s) => s.available && s.time !== slot)[0]?.time }, { ...BOOK, headers: { 'X-Forwarded-For': fakeIp() } });
  ok(dup.status === 409, 'same mobile cannot book twice on one day', dup.data?.message);
  const look = await api('GET', `/public/appointments/${refs[0]}?mobile=${mob(100)}`, null, { anon: true });
  ok(look.status === 200 && look.data.status === 'requested', 'visitor can look up status with reference + mobile');
  ok((await api('GET', `/public/appointments/${refs[0]}?mobile=9999999999`, null, { anon: true })).status === 404, 'lookup with the wrong mobile is refused');

  // ---- admin side
  const list = await api('GET', `/admin/appointments?from=${bookDay}&to=${bookDay}`);
  const mine = (list.data || []).filter((a) => refs.includes(a.ref));
  ok(mine.length === cap, 'admin sees the bookings');
  const conf = await api('PATCH', `/admin/appointments/${mine[0].id}`, { status: 'confirmed', adminNote: 'E2E' });
  ok(conf.status === 200 && conf.data.status === 'confirmed', 'admin confirms an appointment', conf.data?.message);
  const resch = await api('PATCH', `/admin/appointments/${mine[0].id}`, { date: programmeDay, slot: '11:00' });
  ok(resch.status >= 400, 'reschedule onto a programme day is refused', resch.data?.message);
  const onDate = await api('GET', `/admin/appointments/on-date?date=${bookDay}`);
  ok(onDate.data?.count >= cap, 'event form warning endpoint counts bookings on a date', JSON.stringify(onDate.data));
  const cancel = await api('POST', `/public/appointments/${refs[1] || refs[0]}/cancel`, { mobile: refs[1] ? mob(101) : mob(100) }, { anon: true });
  ok(cancel.status === 200 && cancel.data.status === 'cancelled', 'visitor cancels with reference + mobile', cancel.data?.message);
  const again = await api('GET', `/public/appointments/slots?date=${bookDay}`, null, { anon: true });
  ok(again.data.slots.find((s) => s.time === slot)?.remaining === 1, 'cancelled booking frees the place');

  // ---- programme added later on a day that already has bookings -> conflict flag
  const otherSlot = again.data.slots.find((x) => x.available && x.time !== slot)?.time;
  const pending = await api('POST', '/public/appointments', { ...person('P', mob(300)), date: bookDay, slot: otherSlot }, { ...BOOK, headers: { 'X-Forwarded-For': fakeIp() } });
  const ev2 = await api('POST', '/admin/events', { title: 'E2E TEST second programme', category: 'Public Meeting', status: 'published', date: bookDay, startTime: '17:00', venue: 'Test venue', city: 'Test city' });
  const list2 = await api('GET', `/admin/appointments?from=${bookDay}&to=${bookDay}`);
  ok((list2.data || []).some((a) => refs.includes(a.ref) && a.conflict), 'existing bookings are flagged when a programme is added later');
  ok((await api('GET', '/admin/appointments/summary')).data?.conflicts >= 1, 'summary counts conflicts');
  const pendingRow = (list2.data || []).find((a) => a.ref === pending.data?.reference);
  const confirmClash = await api('PATCH', `/admin/appointments/${pendingRow?.id}`, { status: 'confirmed' });
  ok(confirmClash.status === 409, 'a requested booking cannot be confirmed once a programme clashes', confirmClash.data?.message);
  const decline = await api('PATCH', `/admin/appointments/${pendingRow?.id}`, { status: 'rejected' });
  ok(decline.status === 200, 'admin can still reject the clashing booking (visitor sees a message)', decline.data?.statusMessage);

  // ---- holidays
  const hol = await api('POST', '/admin/appointments/blocked-dates', { date: avail[2]?.date || avail[1].date, reason: 'E2E holiday' });
  ok(hol.status === 201 || hol.status === 200, 'admin blocks a date', hol.data?.message);
  if (avail[2]) ok((await api('GET', `/public/appointments/slots?date=${avail[2].date}`, null, { anon: true })).data?.status === 'holiday', 'blocked date is closed for booking');
  if (hol.data?.id) await api('DELETE', `/admin/appointments/blocked-dates/${hol.data.id}`);

  // ---- enquiry (multipart, through the gateway)
  const fd = new FormData();
  for (const [k, v] of Object.entries({ fullName: 'E2E Tester', mobile: '9000000555', email: '', district: 'Test', purpose: 'General', subject: 'E2E test', message: 'Automated test enquiry, please ignore.', 'bot-field': '' })) fd.append(k, v);
  const enq = await api('POST', '/public/enquiries', fd, { ...BOOK, headers: { 'X-Forwarded-For': fakeIp() } });
  ok(enq.status === 201 && enq.data?.reference, 'public enquiry submitted', enq.data?.reference || enq.data?.message);

  // ---- social: simulated + website + WhatsApp approval
  const conn = await api('POST', '/admin/social/accounts/x/connect');
  ok(conn.status === 200 && conn.data?.simulated, 'social account connect (simulate mode)');
  const post = await api('POST', '/admin/social/posts/publish', { caption: 'E2E TEST website update. Please ignore.', hashtags: '', link: '', platforms: ['website', 'x', 'linkedin', 'whatsappChannel'], custom: {} });
  ok(post.status === 200, 'post sent', post.data?.message);
  const r = post.data?.results || {};
  ok(r.website?.status === 'published', 'website destination creates a published update');
  ok(r.x?.status === 'published' && /Simulated/.test(r.x?.message), 'connected account reports a clearly simulated result');
  ok(r.linkedin?.status === 'failed', 'not-connected account fails honestly');
  ok(r.whatsappChannel?.status === 'awaiting_approval' && post.data.status === 'awaiting_approval', 'WhatsApp waits for Super Admin approval');
  const appr = await api('POST', `/admin/social/posts/${post.data.id}/whatsapp/approve`);
  ok(appr.data?.results?.whatsappChannel?.status === 'approved', 'Super Admin approves WhatsApp');
  const posted = await api('POST', `/admin/social/posts/${post.data.id}/whatsapp/posted`);
  ok(posted.data?.results?.whatsappChannel?.status === 'published' && posted.data.status === 'partial', 'marked posted manually; overall partial (LinkedIn failed)');
  const site = await api('GET', '/public/site', null, { anon: true });
  ok((site.data?.updates || []).some((u) => /E2E TEST website update/.test(u.body || '')), 'new update visible on the public site');

  // ---- forged X-Forwarded-For through the gateway must not bypass the booking limit
  let limited = false;
  for (let i = 0; i < Number(env.BOOKING_LIMIT_PER_HOUR || 5) + 2 && !limited; i++) {
    const x = await api('POST', '/public/appointments', { ...person('R', mob(500 + i)), date: '2000-01-01', slot: '10:00' }, { anon: true, headers: { 'X-Forwarded-For': fakeIp() } });
    limited = x.status === 429;
  }
  ok(limited, 'rate limit is not bypassed by a forged X-Forwarded-For header');

  // ---- clean up test content (appointments stay, as history)
  for (const e of [ev.data, ev2.data]) if (e?.id) await api('DELETE', `/admin/events/${e.id}`);
  const upd = (site.data?.updates || []).find((u) => /E2E TEST website update/.test(u.body || ''));
  if (upd) await api('DELETE', `/admin/updates/${upd.id}`);
  await api('POST', '/admin/social/accounts/x/disconnect');
  await api('DELETE', `/admin/social/posts/${post.data.id}`);

  console.log(`\n${pass} passed, ${fail} failed`);
  if (secret && login.data?.mfaSetup) { writeFileSync(secretFile, secret); console.log('Two-factor set up for the bootstrap admin; secret saved to backend/data/dev-admin-totp.txt (local only).'); }
  process.exit(fail ? 1 : 0);
}

main().catch((e) => { console.error(e); process.exit(1); });
