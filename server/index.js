/*
 * ALSHER X — Control Panel + API server (single file, zero dependencies)
 * Node.js 18+ (tested on Node 20)
 * Deployed by .github/workflows/deploy-server.yml
 *
 * Env:
 *   PORT / SERVER_PORT   listen port (default 26318)
 *   ADMIN_PASSWORD       optional override for admin password
 *   DATA_DIR             optional data directory (default ./data)
 */
'use strict';

const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const PORT = Number(process.env.PORT || process.env.SERVER_PORT || 26318);
const DATA_DIR = process.env.DATA_DIR || path.join(__dirname, 'data');
const APK_PATH = path.join(DATA_DIR, 'app.apk');
const DB_PATH = path.join(DATA_DIR, 'data.json');
const MAX_UPLOAD = 250 * 1024 * 1024; // 250 MB
const SESSION_TTL = 7 * 24 * 3600 * 1000;

if (!fs.existsSync(DATA_DIR)) fs.mkdirSync(DATA_DIR, { recursive: true });

// ---------------------------------------------------------------- state
function defaultState() {
  return {
    adminPassword: crypto.randomBytes(4).toString('hex'),
    app: { versionCode: 0, versionName: '', size: 0, notes: '', uploadedAt: 0 },
    minVersionCode: 0,
    nextNotifId: 1,
    notifications: [],
    reports: [],
    devices: {},
    stats: { downloads: 0 }
  };
}

let state = defaultState();
function loadState() {
  try {
    if (fs.existsSync(DB_PATH)) {
      const raw = JSON.parse(fs.readFileSync(DB_PATH, 'utf8'));
      state = Object.assign(defaultState(), raw);
      state.app = Object.assign({ versionCode: 0, versionName: '', size: 0, notes: '', uploadedAt: 0 }, raw.app || {});
      state.stats = Object.assign({ downloads: 0 }, raw.stats || {});
      if (!state.nextNotifId) state.nextNotifId = 1;
      if (!Array.isArray(state.notifications)) state.notifications = [];
      if (!Array.isArray(state.reports)) state.reports = [];
      if (!state.devices) state.devices = {};
    } else {
      state = defaultState();
      saveState();
    }
  } catch (e) {
    console.error('State load error, starting fresh:', e.message);
    state = defaultState();
    saveState();
  }
}
let saveTimer = null;
function saveState() {
  try {
    const tmp = DB_PATH + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(state));
    fs.renameSync(tmp, DB_PATH);
  } catch (e) {
    console.error('State save error:', e.message);
  }
}
loadState();
if (process.env.ADMIN_PASSWORD) state.adminPassword = String(process.env.ADMIN_PASSWORD);

const sessions = new Map();
function newSession() {
  const t = crypto.randomBytes(24).toString('hex');
  sessions.set(t, Date.now() + SESSION_TTL);
  return t;
}
function parseCookies(req) {
  const out = {};
  const h = req.headers.cookie || '';
  h.split(';').forEach(p => {
    const i = p.indexOf('=');
    if (i > 0) out[p.slice(0, i).trim()] = decodeURIComponent(p.slice(i + 1).trim());
  });
  return out;
}
function isAdmin(req) {
  const t = parseCookies(req).alsher_admin;
  if (!t) return false;
  const exp = sessions.get(t);
  if (!exp) return false;
  if (exp < Date.now()) { sessions.delete(t); return false; }
  return true;
}

// ---------------------------------------------------------------- helpers
function send(res, status, obj, headers) {
  const body = Buffer.from(JSON.stringify(obj));
  res.writeHead(status, Object.assign({
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': body.length,
    'Cache-Control': 'no-store',
    'Access-Control-Allow-Origin': '*'
  }, headers || {}));
  res.end(body);
}
function sendHtml(res, status, html, headers) {
  const body = Buffer.from(html, 'utf8');
  res.writeHead(status, Object.assign({
    'Content-Type': 'text/html; charset=utf-8',
    'Content-Length': body.length,
    'Cache-Control': 'no-store'
  }, headers || {}));
  res.end(body);
}
function readBody(req, limit) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    let done = false;
    req.on('data', c => {
      if (done) return;
      size += c.length;
      if (size > limit) { done = true; reject(new Error('too_large')); req.destroy(); return; }
      chunks.push(c);
    });
    req.on('end', () => { if (!done) { done = true; resolve(Buffer.concat(chunks)); } });
    req.on('error', e => { if (!done) { done = true; reject(e); } });
  });
}
async function readJson(req, limit) {
  try {
    const b = await readBody(req, limit || 65536);
    if (!b.length) return {};
    const o = JSON.parse(b.toString('utf8'));
    return (o && typeof o === 'object') ? o : null;
  } catch (e) {
    return null;
  }
}
function str(v, max) {
  return String(v == null ? '' : v).trim().slice(0, max || 500);
}
function baseUrl(req) {
  const host = req.headers['x-forwarded-host'] || req.headers.host || ('localhost:' + PORT);
  const proto = req.headers['x-forwarded-proto'] || 'http';
  return proto + '://' + host;
}
function pushNotification(fields) {
  const n = {
    id: state.nextNotifId++,
    title: fields.title,
    body: fields.body,
    kind: fields.kind || 'general',
    reportId: fields.reportId || null,
    targetDevice: fields.targetDevice || null,
    createdAt: Date.now()
  };
  state.notifications.push(n);
  if (state.notifications.length > 500) state.notifications = state.notifications.slice(-500);
  return n;
}

// ---------------------------------------------------------------- public API
function handleUpdate(req, res, u) {
  const vc = parseInt(u.searchParams.get('vc') || '0', 10) || 0;
  const app = state.app;
  const hasApk = !!app.versionCode && fs.existsSync(APK_PATH);
  const hasUpdate = hasApk && app.versionCode > vc;
  send(res, 200, {
    hasUpdate,
    force: hasApk && vc < (state.minVersionCode || 0),
    currentVersionCode: vc,
    latest: hasApk ? {
      versionCode: app.versionCode,
      versionName: app.versionName,
      size: app.size,
      url: baseUrl(req) + '/api/app.apk',
      notes: app.notes || '',
      uploadedAt: app.uploadedAt
    } : null,
    serverTime: Date.now()
  });
}

function serveApk(req, res) {
  const app = state.app;
  if (!app.versionCode || !fs.existsSync(APK_PATH)) return send(res, 404, { error: 'no_apk' });
  let stat;
  try { stat = fs.statSync(APK_PATH); } catch (e) { return send(res, 404, { error: 'no_apk' }); }
  const headers = {
    'Content-Type': 'application/vnd.android.package-archive',
    'Content-Disposition': 'attachment; filename="alsher-x-' + (app.versionName || app.versionCode) + '.apk"',
    'Accept-Ranges': 'bytes',
    'Cache-Control': 'no-store'
  };
  let start = 0, end = stat.size - 1, status = 200;
  const range = req.headers.range;
  if (range) {
    const m = /bytes=(\d*)-(\d*)/.exec(range);
    if (m) {
      if (m[1] !== '') start = parseInt(m[1], 10);
      if (m[2] !== '') end = parseInt(m[2], 10);
      if (isNaN(start) || start < 0 || start >= stat.size) { res.writeHead(416, { 'Content-Range': 'bytes */' + stat.size }); return res.end(); }
      if (isNaN(end) || end >= stat.size) end = stat.size - 1;
      if (end < start) end = start;
      status = 206;
      headers['Content-Range'] = 'bytes ' + start + '-' + end + '/' + stat.size;
    }
  }
  headers['Content-Length'] = end - start + 1;
  res.writeHead(status, headers);
  if (req.method === 'HEAD') return res.end();
  if (!range) {
    state.stats.downloads = (state.stats.downloads || 0) + 1;
    saveState();
  }
  fs.createReadStream(APK_PATH, { start, end }).on('error', () => { try { res.end(); } catch (e) {} }).pipe(res);
}

function handleReport(req, res) {
  readJson(req, 65536).then(body => {
    if (!body) return send(res, 400, { error: 'bad_json' });
    const message = str(body.message, 4000);
    if (message.length < 2) return send(res, 400, { error: 'message_required' });
    const deviceId = str(body.deviceId, 80) || 'unknown';
    const r = {
      id: 'r' + Date.now().toString(36) + crypto.randomBytes(2).toString('hex'),
      deviceId,
      studentId: str(body.studentId, 40),
      name: str(body.name, 80),
      type: str(body.type, 40) || 'عام',
      message,
      appVersion: str(body.appVersion, 40),
      status: 'open',
      createdAt: Date.now(),
      userReadAt: 0,
      replies: []
    };
    state.reports.push(r);
    if (state.reports.length > 2000) state.reports = state.reports.slice(-2000);
    if (body.deviceId) {
      const d = state.devices[deviceId] || { firstSeen: Date.now() };
      d.lastSeen = Date.now();
      state.devices[deviceId] = d;
    }
    saveState();
    send(res, 200, { ok: true, id: r.id });
  }).catch(() => send(res, 400, { error: 'bad_request' }));
}

function publicReport(r) {
  return {
    id: r.id,
    type: r.type,
    message: r.message,
    status: r.status,
    createdAt: r.createdAt,
    replies: (r.replies || []).map(x => ({ from: x.from, text: x.text, createdAt: x.createdAt })),
    userUnread: (r.replies || []).some(x => (x.createdAt || 0) > (r.userReadAt || 0))
  };
}

function handleMyReports(req, res, u) {
  const deviceId = str(u.searchParams.get('deviceId') || '', 80);
  if (!deviceId) return send(res, 400, { error: 'device_required' });
  const list = state.reports.filter(r => r.deviceId === deviceId).map(publicReport).reverse();
  send(res, 200, { reports: list, unread: list.filter(r => r.userUnread).length });
}

function handleNotifications(req, res, u) {
  const since = parseInt(u.searchParams.get('since') || '0', 10) || 0;
  const deviceId = str(u.searchParams.get('deviceId') || '', 80);
  const out = [];
  for (const n of state.notifications) {
    if (n.id <= since) continue;
    if (n.targetDevice && n.targetDevice !== deviceId) continue;
    out.push({ id: n.id, title: n.title, body: n.body, kind: n.kind, reportId: n.reportId || null, createdAt: n.createdAt });
  }
  send(res, 200, { notifications: out, lastId: state.nextNotifId - 1 });
}

function handleDevice(req, res) {
  readJson(req, 16384).then(body => {
    const deviceId = str(body && body.deviceId, 80);
    if (!deviceId) return send(res, 400, { error: 'device_required' });
    const d = state.devices[deviceId] || { firstSeen: Date.now() };
    d.lastSeen = Date.now();
    if (body.appVersion) d.appVersion = str(body.appVersion, 40);
    if (body.versionCode) d.versionCode = parseInt(body.versionCode, 10) || 0;
    if (body.platform) d.platform = str(body.platform, 30);
    state.devices[deviceId] = d;
    saveState();
    send(res, 200, { ok: true });
  }).catch(() => send(res, 400, { error: 'bad_request' }));
}

function handleAck(req, res) {
  readJson(req, 16384).then(body => {
    const deviceId = str(body && body.deviceId, 80);
    if (!deviceId) return send(res, 400, { error: 'device_required' });
    const now = Date.now();
    for (const r of state.reports) {
      if (r.deviceId === deviceId) r.userReadAt = now;
    }
    saveState();
    send(res, 200, { ok: true });
  }).catch(() => send(res, 400, { error: 'bad_request' }));
}

// ---------------------------------------------------------------- admin API
function handleAdmin(req, res, u) {
  const p = u.pathname;

  if (p === '/admin/api/login' && req.method === 'POST') {
    return readJson(req, 4096).then(body => {
      const pass = str(body && body.password, 200);
      if (!pass || pass !== state.adminPassword) return send(res, 401, { error: 'wrong_password' });
      const token = newSession();
      send(res, 200, { ok: true }, {
        'Set-Cookie': 'alsher_admin=' + token + '; HttpOnly; SameSite=Strict; Path=/; Max-Age=' + Math.floor(SESSION_TTL / 1000)
      });
    });
  }

  if (!isAdmin(req)) return send(res, 401, { error: 'unauthorized' });

  if (p === '/admin/api/logout' && req.method === 'POST') {
    const t = parseCookies(req).alsher_admin;
    if (t) sessions.delete(t);
    return send(res, 200, { ok: true }, { 'Set-Cookie': 'alsher_admin=; Path=/; Max-Age=0' });
  }

  if (p === '/admin/api/state' && req.method === 'GET') {
    const reports = state.reports.slice().reverse().map(r => ({
      id: r.id, deviceId: r.deviceId, studentId: r.studentId, name: r.name, type: r.type,
      message: r.message, appVersion: r.appVersion, status: r.status, createdAt: r.createdAt,
      replies: r.replies || [],
      needsReply: !(r.replies || []).some(x => x.from === 'admin')
    }));
    return send(res, 200, {
      app: Object.assign({}, state.app, { hasApk: !!state.app.versionCode && fs.existsSync(APK_PATH) }),
      notifications: state.notifications.slice().reverse().filter(n => !n.targetDevice),
      reports,
      deviceCount: Object.keys(state.devices).length,
      stats: state.stats || { downloads: 0 },
      openReports: reports.filter(r => r.status === 'open' && r.needsReply).length
    });
  }

  // Upload APK: raw binary body, headers x-version-code + x-version-name
  if (p === '/admin/api/upload' && req.method === 'POST') {
    const vc = parseInt(req.headers['x-version-code'] || '0', 10) || 0;
    let vn = '';
    try { vn = decodeURIComponent(req.headers['x-version-name'] || ''); } catch (e) { vn = ''; }
    vn = str(vn, 40) || String(vc);
    if (vc < 1) return send(res, 400, { error: 'version_code_required' });
    return new Promise(resolve => {
      const tmp = APK_PATH + '.tmp';
      const out = fs.createWriteStream(tmp);
      let size = 0, aborted = false, head = Buffer.alloc(0);
      const fail = (code, err) => {
        if (aborted) return; aborted = true;
        try { out.destroy(); } catch (e) {}
        try { fs.unlinkSync(tmp); } catch (e) {}
        send(res, code, { error: err });
        resolve();
      };
      req.on('data', c => {
        if (aborted) return;
        size += c.length;
        if (size > MAX_UPLOAD) return fail(413, 'too_large');
        if (head.length < 4) head = Buffer.concat([head, c.slice(0, 4 - head.length)]);
        if (!out.write(c)) { req.pause(); out.once('drain', () => req.resume()); }
      });
      req.on('aborted', () => fail(400, 'aborted'));
      req.on('error', () => fail(400, 'upload_error'));
      req.on('end', () => {
        if (aborted) return;
        out.end(() => {
          if (head.length < 2 || head[0] !== 0x50 || head[1] !== 0x4b) return fail(400, 'not_apk');
          try {
            fs.renameSync(tmp, APK_PATH);
          } catch (e) { return fail(500, 'save_failed'); }
          state.app = { versionCode: vc, versionName: vn, size, notes: '', uploadedAt: Date.now() };
          saveState();
          send(res, 200, { ok: true, app: Object.assign({}, state.app, { hasApk: true }) });
          resolve();
        });
      });
    });
  }

  if (p === '/admin/api/update-info' && req.method === 'POST') {
    return readJson(req).then(body => {
      if (!body) return send(res, 400, { error: 'bad_json' });
      if (body.notes != null) state.app.notes = str(body.notes, 2000);
      if (body.versionName) state.app.versionName = str(body.versionName, 40);
      if (body.minVersionCode != null) state.minVersionCode = Math.max(0, parseInt(body.minVersionCode, 10) || 0);
      saveState();
      send(res, 200, { ok: true, app: state.app });
    });
  }

  if (p === '/admin/api/notification' && req.method === 'POST') {
    return readJson(req).then(body => {
      const title = str(body && body.title, 120);
      const message = str(body && body.body, 1000);
      if (!title && !message) return send(res, 400, { error: 'empty' });
      const n = pushNotification({ title: title || 'إشعار جديد', body: message, kind: 'general' });
      saveState();
      send(res, 200, { ok: true, notification: n });
    });
  }

  let m = /^\/admin\/api\/notification\/(\d+)$/.exec(p);
  if (m && req.method === 'DELETE') {
    const id = Number(m[1]);
    state.notifications = state.notifications.filter(n => n.id !== id);
    saveState();
    return send(res, 200, { ok: true });
  }

  m = /^\/admin\/api\/report\/([^/]+)\/reply$/.exec(p);
  if (m && req.method === 'POST') {
    const id = decodeURIComponent(m[1]);
    const r = state.reports.find(x => x.id === id);
    if (!r) return send(res, 404, { error: 'not_found' });
    return readJson(req).then(body => {
      const text = str(body && body.text, 2000);
      if (!text) return send(res, 400, { error: 'text_required' });
      const reply = { from: 'admin', text, createdAt: Date.now() };
      r.replies.push(reply);
      r.status = 'answered';
      r.userReadAt = 0;
      pushNotification({
        title: 'رد على بلاغك',
        body: text.slice(0, 140),
        kind: 'reply',
        reportId: r.id,
        targetDevice: r.deviceId
      });
      saveState();
      send(res, 200, { ok: true, report: publicReport(r) });
    });
  }

  m = /^\/admin\/api\/report\/([^/]+)\/close$/.exec(p);
  if (m && req.method === 'POST') {
    const id = decodeURIComponent(m[1]);
    const r = state.reports.find(x => x.id === id);
    if (!r) return send(res, 404, { error: 'not_found' });
    r.status = r.status === 'closed' ? 'answered' : 'closed';
    saveState();
    return send(res, 200, { ok: true, status: r.status });
  }

  if (p === '/admin/api/password' && req.method === 'POST') {
    return readJson(req).then(body => {
      const cur = str(body && body.current, 200);
      const next = str(body && body.next, 200);
      if (cur !== state.adminPassword) return send(res, 401, { error: 'wrong_password' });
      if (next.length < 6) return send(res, 400, { error: 'password_too_short' });
      state.adminPassword = next;
      saveState();
      send(res, 200, { ok: true });
    });
  }

  send(res, 404, { error: 'not_found' });
}

// ---------------------------------------------------------------- routes
const server = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://localhost');
  const p = u.pathname;

  try {
    if (req.method === 'OPTIONS') {
      res.writeHead(204, {
        'Access-Control-Allow-Origin': '*',
        'Access-Control-Allow-Methods': 'GET,POST,DELETE,OPTIONS',
        'Access-Control-Allow-Headers': 'Content-Type'
      });
      return res.end();
    }

    if (p === '/') { res.writeHead(302, { Location: '/admin' }); return res.end(); }
    if (p === '/admin' || p === '/admin/') return sendHtml(res, 200, ADMIN_HTML);
    if (p.startsWith('/admin/api/')) return handleAdmin(req, res, u);

    if (p === '/api/ping') return send(res, 200, { ok: true, name: 'ALSHER X', time: Date.now() });
    if (p === '/api/update') return handleUpdate(req, res, u);
    if (p === '/api/app.apk' || p === '/download/app.apk' || p === '/app.apk') return serveApk(req, res);
    if (p === '/api/report' && req.method === 'POST') return handleReport(req, res);
    if (p === '/api/reports' && req.method === 'GET') return handleMyReports(req, res, u);
    if (p === '/api/reports/ack' && req.method === 'POST') return handleAck(req, res);
    if (p === '/api/notifications' && req.method === 'GET') return handleNotifications(req, res, u);
    if (p === '/api/device' && req.method === 'POST') return handleDevice(req, res);
    if (p === '/privacy' || p === '/privacy.html') return sendHtml(res, 200, PRIVACY_HTML);
    if (p === '/favicon.ico') { res.writeHead(204); return res.end(); }

    send(res, 404, { error: 'not_found' });
  } catch (e) {
    console.error('Request error:', e && e.message);
    try { if (!res.headersSent) send(res, 500, { error: 'server_error' }); else res.end(); } catch (e2) {}
  }
});
server.requestTimeout = 0;
server.headersTimeout = 60000;
server.keepAliveTimeout = 65000;

server.listen(PORT, '0.0.0.0', () => {
  console.log('==============================================');
  console.log(' ALSHER X server is running on port ' + PORT);
  console.log(' Admin panel: /admin');
  console.log(' Admin password: ' + state.adminPassword);
  console.log(' APK version: ' + (state.app.versionCode ? state.app.versionName + ' (' + state.app.versionCode + ')' : 'none'));
  console.log('==============================================');
});

// ---------------------------------------------------------------- pages
const PRIVACY_HTML = `<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>سياسة الخصوصية — ALSHER X</title>
<style>
  body { margin:0; font-family: system-ui, -apple-system, "Segoe UI", Tahoma, Arial, sans-serif; background:#020617; color:#e2e8f0; line-height:1.9; }
  .wrap { max-width: 760px; margin: 0 auto; padding: 28px 20px 60px; }
  h1 { color:#22d3ee; font-size: 26px; margin: 6px 0 2px; }
  h2 { color:#67e8f9; font-size: 18px; margin-top: 28px; }
  .muted { color:#94a3b8; font-size: 13px; }
  .card { background: rgba(30,41,59,.6); border:1px solid rgba(0,242,254,.2); border-radius: 18px; padding: 18px 20px; margin-top: 18px; }
  a { color:#38bdf8; }
  ul { padding-right: 20px; }
  .en { direction: ltr; text-align: left; border-top: 1px solid rgba(148,163,184,.25); margin-top: 36px; padding-top: 20px; }
</style>
</head>
<body>
<div class="wrap">
  <h1>ALSHER X</h1>
  <div class="muted">سياسة الخصوصية — آخر تحديث: 25 ديسمبر 2026</div>
  <div class="card">
    <h2>ما هو التطبيق؟</h2>
    <p>ALSHER X تطبيق تعليمي يساعد الطلاب على مراجعة وحل أسئلة منصة كوريو التعليمية (QuReo) باستخدام بيانات حسابه الدراسي.</p>
    <h2>البيانات التي نجمعها</h2>
    <ul>
      <li>معرّف الجهاز (Android ID) وإصدار التطبيق — للتأكد من وصول التحديثات والإشعارات.</li>
      <li>البلاغات التي ترسلها من داخل التطبيق (نص الرسالة ونوعها) والردود عليها.</li>
      <li>إحصائيات مجهولة عن عدد مرات تحميل التطبيق على الخادم.</li>
    </ul>
    <h2>بيانات حسابك الدراسي</h2>
    <p>رقم الطالب وكلمة المرور تُحفظ على جهازك فقط ولا تُرسل إلى خادم التطبيق. تُرسل مباشرة إلى منصة كوريو الرسمية لتسجيل الدخول.</p>
    <h2>الإعلانات</h2>
    <p>يستخدم التطبيق إعلانات Google AdMob التي قد تجمع معرّف الإعلانات وفق سياسة خصوصية Google:
    <a href="https://policies.google.com/privacy">policies.google.com/privacy</a></p>
    <h2>الأذونات</h2>
    <ul>
      <li>الإنترنت: لتسجيل الدخول وحل الأسئلة وتحميل التحديثات.</li>
      <li>الوصول للشبكة: للتحقق من الاتصال بالإنترنت.</li>
      <li>الإشعارات: لإرسال إشعارات التحديثات والردود على البلاغات.</li>
      <li>تثبيت التطبيقات: لتثبيت تحديثات التطبيق بعد تحميلها.</li>
    </ul>
    <h2>التواصل</h2>
    <p>لأي استفسار: <a href="https://t.me/hoda14525">t.me/hoda14525</a> أو قناة التطبيق <a href="https://t.me/ALSHER_X">t.me/ALSHER_X</a>.</p>
  </div>
  <div class="en">
    <h2 style="color:#67e8f9;font-size:18px">Privacy Policy (English)</h2>
    <p>ALSHER X is an educational app that helps students review and answer questions from the QuReo learning platform using their own student account.</p>
    <p><b>Data we collect:</b> device identifier (Android ID), app version, reports you send from the app and our replies, and anonymous download counts. <b>Student credentials</b> are stored only on your device and are sent directly to the official QuReo platform for sign-in; they are not sent to our servers. The app shows Google AdMob ads, which may collect an advertising identifier under Google's privacy policy (<a href="https://policies.google.com/privacy">policies.google.com/privacy</a>). Permissions: Internet, network state, notifications, and installing app updates.</p>
    <p>Contact: <a href="https://t.me/hoda14525">t.me/hoda14525</a> — Last updated: December 25, 2026.</p>
  </div>
</div>
</body>
</html>`;

const ADMIN_HTML = `<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>ALSHER X — لوحة التحكم</title>
<style>
  * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
  body { margin:0; font-family: system-ui, -apple-system, "Segoe UI", Tahoma, Arial, sans-serif; background: radial-gradient(circle at 50% 0%, #0b1a33 0%, #020617 60%); color:#e2e8f0; min-height:100vh; }
  .wrap { max-width: 820px; margin: 0 auto; padding: 18px 14px 60px; }
  h1 { font-size: 22px; margin: 6px 0; font-weight: 900; }
  .cyan { color:#22d3ee; }
  .muted { color:#94a3b8; font-size: 12px; }
  .card { background: linear-gradient(155deg, rgba(30,41,59,.82), rgba(15,23,42,.94)); border:1px solid rgba(0,242,254,.16); border-radius: 20px; padding: 16px; margin-top: 14px; box-shadow: 0 8px 24px rgba(0,0,0,.3); }
  .row { display:flex; gap:10px; align-items:center; flex-wrap: wrap; }
  .grow { flex:1; min-width: 0; }
  input, textarea, select { width:100%; background: rgba(2,6,23,.65); border:1px solid rgba(148,163,184,.25); color:#f1f5f9; border-radius: 12px; padding: 11px 12px; font-family: inherit; font-size: 14px; outline: none; }
  input:focus, textarea:focus { border-color:#22d3ee; }
  textarea { resize: vertical; min-height: 84px; line-height: 1.7; }
  label { display:block; font-size: 12px; font-weight: 700; color:#94a3b8; margin: 10px 0 5px; }
  button { border:0; cursor:pointer; border-radius: 12px; padding: 11px 16px; font-weight: 800; font-size: 14px; font-family: inherit; color:#fff; background: linear-gradient(135deg,#00c6ff,#2563eb); }
  button:active { transform: scale(.97); }
  button.ghost { background: rgba(148,163,184,.14); color:#cbd5e1; border:1px solid rgba(148,163,184,.25); }
  button.danger { background: rgba(239,68,68,.16); color:#f87171; border:1px solid rgba(239,68,68,.35); }
  button.small { padding: 7px 12px; font-size: 12px; border-radius: 10px; }
  button:disabled { opacity:.5; }
  .tabs { display:flex; gap:8px; margin-top: 14px; overflow-x:auto; padding-bottom: 4px; }
  .tab { flex:0 0 auto; padding: 9px 14px; border-radius: 999px; background: rgba(30,41,59,.7); border:1px solid rgba(148,163,184,.18); color:#94a3b8; font-weight:800; font-size:13px; cursor:pointer; }
  .tab.active { background: linear-gradient(135deg, rgba(0,242,254,.22), rgba(37,99,235,.2)); border-color: rgba(0,242,254,.55); color:#fff; }
  .badge { display:inline-flex; align-items:center; justify-content:center; min-width: 18px; height: 18px; padding: 0 5px; border-radius: 999px; background:#ef4444; color:#fff; font-size: 11px; font-weight:900; margin-right:4px; }
  .pill { display:inline-block; padding: 3px 10px; border-radius: 999px; font-size: 11px; font-weight: 800; background: rgba(0,242,254,.12); color:#67e8f9; border:1px solid rgba(0,242,254,.3); }
  .pill.ok { background: rgba(16,185,129,.14); color:#6ee7b7; border-color: rgba(16,185,129,.35); }
  .pill.warn { background: rgba(245,158,11,.14); color:#fcd34d; border-color: rgba(245,158,11,.35); }
  .pill.gray { background: rgba(148,163,184,.12); color:#94a3b8; border-color: rgba(148,163,184,.28); }
  .bar { height: 10px; border-radius: 999px; background: rgba(2,6,23,.75); overflow: hidden; border: 1px solid rgba(255,255,255,.08); margin-top: 10px; }
  .bar > div { height:100%; width:0%; border-radius:999px; background: linear-gradient(90deg,#00f2fe,#4facfe,#7c3aed); transition: width .2s; }
  .msg { padding: 12px 14px; border-radius: 14px; margin-top: 12px; font-weight: 700; font-size: 13px; }
  .msg.ok { background: rgba(16,185,129,.14); border:1px solid rgba(16,185,129,.4); color:#6ee7b7; }
  .msg.err { background: rgba(239,68,68,.14); border:1px solid rgba(239,68,68,.4); color:#fca5a5; }
  .chat { display:flex; flex-direction:column; gap:8px; margin-top: 10px; }
  .bubble { max-width: 88%; padding: 9px 12px; border-radius: 14px; font-size: 13.5px; line-height: 1.7; white-space: pre-wrap; word-break: break-word; }
  .bubble.user { align-self: flex-start; background: rgba(30,41,59,.9); border:1px solid rgba(148,163,184,.2); }
  .bubble.admin { align-self: flex-end; background: rgba(0,242,254,.12); border:1px solid rgba(0,242,254,.3); }
  .bubble .t { display:block; font-size: 10px; color:#94a3b8; margin-top:4px; }
  .notif-item { display:flex; gap:10px; align-items:flex-start; padding: 11px 0; border-bottom: 1px dashed rgba(148,163,184,.18); }
  .notif-item:last-child { border-bottom: 0; }
  .stat { display:grid; grid-template-columns: 1fr 1fr 1fr; gap: 10px; }
  .stat .box { background: rgba(2,6,23,.5); border:1px solid rgba(0,242,254,.14); border-radius: 16px; padding: 12px; text-align:center; }
  .stat .num { font-size: 22px; font-weight: 900; color:#22d3ee; }
  .stat .lbl { font-size: 11px; color:#94a3b8; font-weight: 700; }
  .hidden { display:none !important; }
  .spinner { width: 16px; height: 16px; border: 2px solid rgba(255,255,255,.25); border-top-color:#fff; border-radius:50%; display:inline-block; vertical-align:middle; animation: spin .8s linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }
</style>
</head>
<body>
<div class="wrap">
  <div id="loginView" class="hidden">
    <div class="card" style="margin-top: 60px; text-align:center;">
      <h1>ALSHER <span class="cyan">X</span></h1>
      <div class="muted">لوحة تحكم التطبيق</div>
      <div style="margin-top: 18px; text-align:right;">
        <label>كلمة المرور</label>
        <input id="loginPass" type="password" placeholder="كلمة مرور اللوحة">
        <div class="muted" style="margin-top:8px;">كلمة المرور تظهر في سجل تشغيل الخادم (Console) في ألتير.</div>
        <button style="width:100%;margin-top:14px;" onclick="doLogin()">دخول</button>
        <div id="loginMsg" class="msg err hidden"></div>
      </div>
    </div>
  </div>

  <div id="mainView" class="hidden">
    <div class="row">
      <h1 class="grow">ALSHER <span class="cyan">X</span> <span class="muted" style="font-weight:400">&nbsp;لوحة التحكم</span></h1>
      <button class="ghost small" onclick="doLogout()">خروج</button>
    </div>
    <div class="tabs" id="tabs"></div>
    <div id="content"></div>
  </div>
</div>

<script>
var tab = 'updates';
var st = null;
var drafts = {};
var busy = false;
var uploadPct = 0;

function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function(c){ return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]; }); }
function fmtTime(t) { if (!t) return '-'; var d = new Date(t); try { return d.toLocaleDateString('ar-EG') + ' ' + d.toLocaleTimeString('ar-EG', {hour:'2-digit', minute:'2-digit'}); } catch(e) { return d.toISOString(); } }
function fmtSize(n) { n = Number(n || 0); if (!n) return '-'; return (n / 1048576).toFixed(2) + ' ميجا'; }
function api(method, path, body) {
  return fetch(path, {
    method: method, credentials: 'same-origin',
    headers: body ? { 'Content-Type': 'application/json' } : {},
    body: body ? JSON.stringify(body) : undefined
  }).then(function(r){ return r.json().catch(function(){ return {}; }).then(function(j){ if (!r.ok) throw new Error(j.error || ('HTTP ' + r.status)); return j; }); });
}
function showLogin() { document.getElementById('loginView').classList.remove('hidden'); document.getElementById('mainView').classList.add('hidden'); }
function showMain() { document.getElementById('loginView').classList.add('hidden'); document.getElementById('mainView').classList.remove('hidden'); }

function doLogin() {
  var pass = document.getElementById('loginPass').value.trim();
  var msg = document.getElementById('loginMsg');
  msg.classList.add('hidden');
  if (!pass) return;
  api('POST', '/admin/api/login', { password: pass }).then(function(){
    document.getElementById('loginPass').value = '';
    load();
  }).catch(function(e){
    msg.textContent = e.message === 'wrong_password' ? 'كلمة المرور غير صحيحة' : ('خطأ: ' + e.message);
    msg.classList.remove('hidden');
  });
}
function doLogout() { api('POST', '/admin/api/logout', {}).then(function(){ st = null; showLogin(); }).catch(function(){}); }

function load() {
  return api('GET', '/admin/api/state').then(function(data){
    st = data; showMain(); render();
  }).catch(function(e){
    if (e.message === 'unauthorized') { st = null; showLogin(); }
  });
}

function render() {
  if (!st) return;
  var tabs = [
    { id: 'updates', label: 'التحديثات' },
    { id: 'notifs', label: 'الإشعارات' },
    { id: 'reports', label: 'البلاغات' + (st.openReports ? '<span class="badge">' + st.openReports + '</span>' : '') },
    { id: 'settings', label: 'الإعدادات' }
  ];
  document.getElementById('tabs').innerHTML = tabs.map(function(t){
    return '<div class="tab' + (tab === t.id ? ' active' : '') + '" onclick="setTab(\'' + t.id + '\')">' + t.label + '</div>';
  }).join('');
  var c = document.getElementById('content');
  if (tab === 'updates') c.innerHTML = renderUpdates();
  else if (tab === 'notifs') c.innerHTML = renderNotifs();
  else if (tab === 'reports') c.innerHTML = renderReports();
  else c.innerHTML = renderSettings();
}
function setTab(t) { tab = t; render(); window.scrollTo(0, 0); }

function renderUpdates() {
  var a = st.app || {};
  var html = '<div class="card">' +
    '<div class="row"><b class="grow">النسخة الحالية على الخادم</b>' +
    (a.hasApk ? '<span class="pill ok">مفعّلة</span>' : '<span class="pill warn">لا يوجد ملف APK</span>') + '</div>' +
    (a.hasApk
      ? '<div style="margin-top:10px;font-size:14px;line-height:2;">الإصدار: <b class="cyan">' + esc(a.versionName) + '</b> &nbsp;•&nbsp; رقم الإصدار (versionCode): <b class="cyan">' + esc(a.versionCode) + '</b><br>الحجم: <b>' + fmtSize(a.size) + '</b> &nbsp;•&nbsp; وقت الرفع: ' + fmtTime(a.uploadedAt) + '</div>'
      : '<div class="muted" style="margin-top:8px;">ارفع ملف APK أول مرة، وبعدها أي مستخدم عنده إصدار أقدم هيظهرله إشعار بالتحديث.</div>') +
    '</div>';

  html += '<div class="card"><b>رفع تحديث جديد (APK)</b>' +
    '<label>رقم الإصدار الجديد (versionCode) — لازم يكون أكبر من الحالي (' + esc(a.versionCode || 0) + ')</label>' +
    '<input id="upVc" type="number" min="' + ((a.versionCode || 0) + 1) + '" value="' + ((a.versionCode || 0) + 1) + '">' +
    '<label>اسم الإصدار (versionName)</label>' +
    '<input id="upVn" type="text" placeholder="مثال: 1.2">' +
    '<label>ملاحظات التحديث (تظهر للمستخدم في رسالة التحديث)</label>' +
    '<textarea id="upNotes" placeholder="مثال: إصلاحات وتحسينات في الأداء"></textarea>' +
    '<label>ملف التطبيق (APK)</label>' +
    '<input id="upFile" type="file" accept=".apk,application/vnd.android.package-archive">' +
    '<div class="bar"><div id="upBar"></div></div>' +
    '<div class="muted" id="upPct" style="margin-top:6px;">0%</div>' +
    '<button id="upBtn" style="width:100%;margin-top:12px;" onclick="doUpload()">رفع ونشر التحديث</button>' +
    '<div id="upMsg"></div></div>';
  return html;
}

function doUpload() {
  var vc = parseInt(document.getElementById('upVc').value, 10) || 0;
  var vn = document.getElementById('upVn').value.trim() || String(vc);
  var notes = document.getElementById('upNotes').value.trim();
  var f = document.getElementById('upFile').files[0];
  var msg = document.getElementById('upMsg');
  var btn = document.getElementById('upBtn');
  msg.className = 'msg hidden';
  if (!f) { msg.className = 'msg err'; msg.textContent = 'اختر ملف APK أولاً'; return; }
  if (vc < 1) { msg.className = 'msg err'; msg.textContent = 'اكتب رقم إصدار صحيح'; return; }
  if (f.size > 250 * 1024 * 1024) { msg.className = 'msg err'; msg.textContent = 'حجم الملف أكبر من 250 ميجا'; return; }
  btn.disabled = true; btn.innerHTML = '<span class="spinner"></span> جاري الرفع...';
  var xhr = new XMLHttpRequest();
  xhr.open('POST', '/admin/api/upload');
  xhr.setRequestHeader('x-version-code', String(vc));
  xhr.setRequestHeader('x-version-name', encodeURIComponent(vn));
  xhr.upload.onprogress = function(ev){
    if (ev.lengthComputable) {
      var pct = Math.round((ev.loaded / ev.total) * 100);
      document.getElementById('upBar').style.width = pct + '%';
      document.getElementById('upPct').textContent = 'جاري رفع الملف... ' + pct + '%';
    }
  };
  xhr.onload = function(){
    btn.disabled = false; btn.textContent = 'رفع ونشر التحديث';
    var res = {};
    try { res = JSON.parse(xhr.responseText); } catch(e) {}
    if (xhr.status === 200 && res.ok) {
      api('POST', '/admin/api/update-info', { notes: notes }).then(function(){
        document.getElementById('upBar').style.width = '100%';
        document.getElementById('upPct').textContent = '100%';
        msg.className = 'msg ok'; msg.textContent = 'تم رفع ونشر التحديث بنجاح ✅';
        return load();
      }).catch(function(e){ msg.className = 'msg err'; msg.textContent = 'تم الرفع لكن فشل حفظ الملاحظات: ' + e.message; });
    } else {
      msg.className = 'msg err'; msg.textContent = 'فشل الرفع: ' + (res.error || ('HTTP ' + xhr.status));
    }
  };
  xhr.onerror = function(){
    btn.disabled = false; btn.textContent = 'رفع ونشر التحديث';
    msg.className = 'msg err'; msg.textContent = 'فشل الاتصال بالخادم أثناء الرفع';
  };
  xhr.send(f);
}

function renderNotifs() {
  var list = st.notifications || [];
  var html = '<div class="card"><b>إرسال إشعار لكل المستخدمين</b>' +
    '<label>عنوان الإشعار</label><input id="ntTitle" type="text" placeholder="مثال: تحديث جديد للتطبيق">' +
    '<label>نص الإشعار</label><textarea id="ntBody" placeholder="اكتب رسالتك للمستخدمين..."></textarea>' +
    '<button style="margin-top:12px;" onclick="sendNotif()">إرسال الإشعار</button>' +
    '<div id="ntMsg"></div></div>';
  html += '<div class="card"><b>الإشعارات المرسلة (' + list.length + ')</b>';
  if (!list.length) html += '<div class="muted" style="margin-top:10px;">لا توجد إشعارات بعد.</div>';
  list.forEach(function(n){
    html += '<div class="notif-item"><div class="grow"><b>' + esc(n.title) + '</b><div style="font-size:13px;color:#cbd5e1;white-space:pre-wrap;">' + esc(n.body) + '</div>' +
      '<div class="muted" style="margin-top:3px;">' + fmtTime(n.createdAt) + (n.targetDevice ? ' • إشعار خاص' : '') + '</div></div>' +
      '<button class="danger small" onclick="delNotif(' + n.id + ')">حذف</button></div>';
  });
  html += '</div>';
  return html;
}

function sendNotif() {
  var t = document.getElementById('ntTitle').value.trim();
  var b = document.getElementById('ntBody').value.trim();
  var msg = document.getElementById('ntMsg');
  msg.className = 'msg hidden';
  if (!t && !b) { msg.className = 'msg err'; msg.textContent = 'اكتب عنوان أو نص الإشعار'; return; }
  api('POST', '/admin/api/notification', { title: t, body: b }).then(function(){
    document.getElementById('ntTitle').value = '';
    document.getElementById('ntBody').value = '';
    msg.className = 'msg ok'; msg.textContent = 'تم إرسال الإشعار ✅';
    return load().then(function(){ document.getElementById('ntMsg').className = 'msg ok'; document.getElementById('ntMsg').textContent = 'تم إرسال الإشعار وتم التوصيل للمستخدمين ✅'; });
  }).catch(function(e){ msg.className = 'msg err'; msg.textContent = 'خطأ: ' + e.message; });
}
function delNotif(id) {
  if (!confirm('حذف هذا الإشعار؟')) return;
  api('DELETE', '/admin/api/notification/' + id).then(load).catch(function(e){ alert('خطأ: ' + e.message); });
}

function renderReports() {
  var list = st.reports || [];
  var html = '<div class="card"><div class="row"><b class="grow">بلاغات المستخدمين</b><span class="muted">' + list.length + ' بلاغ</span></div>';
  if (!list.length) html += '<div class="muted" style="margin-top:10px;">لا توجد بلاغات بعد.</div>';
  html += '</div>';
  list.forEach(function(r){
    var statusPill = r.status === 'closed' ? '<span class="pill gray">مغلق</span>' : (r.needsReply ? '<span class="pill warn">يحتاج رد</span>' : '<span class="pill ok">تم الرد</span>');
    html += '<div class="card">' +
      '<div class="row"><b class="grow">' + esc(r.type) + '</b>' + statusPill + '</div>' +
      '<div class="muted" style="margin-top:4px;">' + fmtTime(r.createdAt) +
        ' • الطالب: ' + esc(r.studentId || r.name || '-') +
        ' • الجهاز: ' + esc((r.deviceId || '').slice(0, 14)) +
        ' • الإصدار: ' + esc(r.appVersion || '-') + '</div>' +
      '<div class="chat">' +
        '<div class="bubble user">' + esc(r.message) + '<span class="t">' + fmtTime(r.createdAt) + '</span></div>' +
        (r.replies || []).map(function(x){
          return '<div class="bubble ' + (x.from === 'admin' ? 'admin' : 'user') + '">' + esc(x.text) + '<span class="t">' + (x.from === 'admin' ? 'الإدارة' : 'المستخدم') + ' • ' + fmtTime(x.createdAt) + '</span></div>';
        }).join('') +
      '</div>' +
      '<div style="margin-top:10px;"><textarea id="rp_' + r.id + '" placeholder="اكتب ردك للمستخدم..." oninput="drafts[\'' + r.id + '\']=this.value">' + esc(drafts[r.id] || '') + '</textarea>' +
      '<div class="row" style="margin-top:8px;"><button class="small" onclick="sendReply(\'' + r.id + '\')">إرسال الرد</button>' +
      '<button class="ghost small" onclick="toggleClose(\'' + r.id + '\')">' + (r.status === 'closed' ? 'إعادة فتح' : 'إغلاق البلاغ') + '</button></div></div>' +
      '</div>';
  });
  return html;
}
function sendReply(id) {
  var el = document.getElementById('rp_' + id);
  var text = el ? el.value.trim() : '';
  if (!text) return alert('اكتب نص الرد أولاً');
  api('POST', '/admin/api/report/' + encodeURIComponent(id) + '/reply', { text: text }).then(function(){
    drafts[id] = '';
    return load();
  }).catch(function(e){ alert('خطأ: ' + e.message); });
}
function toggleClose(id) {
  api('POST', '/admin/api/report/' + encodeURIComponent(id) + '/close', {}).then(load).catch(function(e){ alert('خطأ: ' + e.message); });
}

function renderSettings() {
  return '<div class="card"><b>إحصائيات</b><div class="stat" style="margin-top:12px;">' +
    '<div class="box"><div class="num">' + esc(st.deviceCount || 0) + '</div><div class="lbl">جهاز مسجّل</div></div>' +
    '<div class="box"><div class="num">' + esc((st.stats && st.stats.downloads) || 0) + '</div><div class="lbl">مرة تحميل</div></div>' +
    '<div class="box"><div class="num">' + esc((st.reports || []).length) + '</div><div class="lbl">بلاغ</div></div>' +
    '</div></div>' +
    '<div class="card"><b>تغيير كلمة مرور اللوحة</b>' +
    '<label>كلمة المرور الحالية</label><input id="pwCur" type="password">' +
    '<label>كلمة المرور الجديدة (6 أحرف على الأقل)</label><input id="pwNew" type="password">' +
    '<button style="margin-top:12px;" onclick="changePw()">تغيير كلمة المرور</button><div id="pwMsg"></div></div>' +
    '<div class="card"><b>روابط مهمة</b><div style="margin-top:8px;line-height:2.1;font-size:13px;">' +
    'واجهة API للتطبيق: <span class="cyan">' + esc(location.origin) + '/api/update</span><br>' +
    'رابط تحميل آخر إصدار: <span class="cyan">' + esc(location.origin) + '/download/app.apk</span><br>' +
    'سياسة الخصوصية (للمتجر): <span class="cyan">' + esc(location.origin) + '/privacy</span></div></div>';
}
function changePw() {
  var cur = document.getElementById('pwCur').value;
  var nw = document.getElementById('pwNew').value;
  var msg = document.getElementById('pwMsg');
  msg.className = 'msg hidden';
  api('POST', '/admin/api/password', { current: cur, next: nw }).then(function(){
    msg.className = 'msg ok'; msg.textContent = 'تم تغيير كلمة المرور ✅';
  }).catch(function(e){
    msg.className = 'msg err'; msg.textContent = e.message === 'wrong_password' ? 'كلمة المرور الحالية غير صحيحة' : (e.message === 'password_too_short' ? 'كلمة المرور الجديدة قصيرة جداً' : ('خطأ: ' + e.message));
  });
}

document.addEventListener('keydown', function(e){ if (e.key === 'Enter' && !document.getElementById('loginView').classList.contains('hidden')) doLogin(); });
load();
setInterval(function(){
  if (!st) return;
  var ae = document.activeElement;
  if (ae && (ae.tagName === 'INPUT' || ae.tagName === 'TEXTAREA' || ae.tagName === 'SELECT')) return;
  load();
}, 10000);
</script>
</body>
</html>`;
