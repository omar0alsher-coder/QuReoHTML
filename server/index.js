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
const https = require('https');
const net = require('net');
const tls = require('tls');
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
    app: { versionCode: 0, versionName: '', size: 0, notes: '', uploadedAt: 0, downloadUrl: '' },
    minVersionCode: 0,
    fcmServerKey: '',
    qrProxies: [],
    nextNotifId: 1,
    notifications: [],
    reports: [],
    devices: {},
    stats: { downloads: 0, opensToday: 0, opensDate: '', solvedToday: 0, solvedDate: '', siteVisits: 0, siteVisitsToday: 0, siteVisitsDate: '' }
  };
}

let state = defaultState();
function loadState() {
  try {
    if (fs.existsSync(DB_PATH)) {
      const raw = JSON.parse(fs.readFileSync(DB_PATH, 'utf8'));
      state = Object.assign(defaultState(), raw);
      state.app = Object.assign({ versionCode: 0, versionName: '', size: 0, notes: '', uploadedAt: 0, downloadUrl: '' }, raw.app || {});
      state.stats = Object.assign({ downloads: 0, opensToday: 0, opensDate: '', solvedToday: 0, solvedDate: '', siteVisits: 0, siteVisitsToday: 0, siteVisitsDate: '' }, raw.stats || {});
      if (!state.fcmServerKey) state.fcmServerKey = '';
      if (!Array.isArray(raw.qrProxies)) state.qrProxies = [];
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
  // password header (robust, no session needed)
  const pw = req.headers['x-admin-password'];
  if (pw && pw === state.adminPassword) return true;
  // cookie
  const t = parseCookies(req).alsher_admin;
  if (t) {
    const exp = sessions.get(t);
    if (exp && exp >= Date.now()) return true;
    if (exp) sessions.delete(t);
  }
  // bearer / x-admin-token header
  const h = req.headers['authorization'] || req.headers['x-admin-token'] || '';
  const tok = h.startsWith('Bearer ') ? h.slice(7).trim() : h.trim();
  if (tok) {
    const exp2 = sessions.get(tok);
    if (exp2 && exp2 >= Date.now()) return true;
    if (exp2) sessions.delete(tok);
  }
  return false;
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
  try { process.nextTick(() => sendFcm(n)); } catch (e) {}
  return n;
}

function sendFcm(n) {
  const key = process.env.FCM_SERVER_KEY || state.fcmServerKey || '';
  if (!key) return;
  const tokens = [];
  if (n.targetDevice) {
    const d = state.devices[n.targetDevice];
    if (d && d.fcmToken) tokens.push(d.fcmToken);
  } else {
    for (const id in state.devices) {
      const d = state.devices[id];
      if (d && d.fcmToken) tokens.push(d.fcmToken);
    }
  }
  if (!tokens.length) return;
  const payload = JSON.stringify({
    notification: { title: n.title, body: n.body, sound: 'default' },
    data: { kind: n.kind || 'general', reportId: n.reportId ? String(n.reportId) : '', notifId: String(n.id) },
    priority: 'high'
  });
  for (const token of tokens) {
    try {
      const body = JSON.stringify(Object.assign(JSON.parse(payload), { to: token }));
      const req = https.request({
        hostname: 'fcm.googleapis.com',
        path: '/fcm/send',
        method: 'POST',
        headers: {
          'Authorization': 'key=' + key,
          'Content-Type': 'application/json',
          'Content-Length': Buffer.byteLength(body)
        }
      }, res => { res.resume(); });
      req.on('error', () => {});
      req.write(body);
      req.end();
    } catch (e) {}
  }
}

// ---------------------------------------------------------------- public API
function handleUpdate(req, res, u) {
  const vc = parseInt(u.searchParams.get('vc') || '0', 10) || 0;
  const vn = u.searchParams.get('vn') || '';
  const app = state.app;
  const hasApk = !!app.versionCode && fs.existsSync(APK_PATH);
  const nameDiffers = !!vn && !!app.versionName && app.versionName !== vn;
  const noNameInfo = !vn || !app.versionName;
  const hasUpdate = hasApk && (nameDiffers || (noNameInfo && app.versionCode > vc));
  send(res, 200, {
    hasUpdate,
    force: hasApk && vc < (state.minVersionCode || 0),
    currentVersionCode: vc,
    latest: hasApk ? {
      versionCode: app.versionCode,
      versionName: app.versionName,
      size: app.size,
      url: (app.downloadUrl && /^https?:\/\//i.test(app.downloadUrl)) ? app.downloadUrl : (baseUrl(req) + '/api/app.apk'),
      notes: app.notes || '',
      uploadedAt: app.uploadedAt
    } : null,
    downloads: state.stats.downloads || 0,
    siteVisits: state.stats.siteVisits || 0,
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
    const today = new Date().toISOString().slice(0, 10);
    const yesterday = new Date(Date.now() - 86400000).toISOString().slice(0, 10);
    const d = state.devices[deviceId] || { firstSeen: Date.now(), firstSeenDate: today };
    if (!d.firstSeen) d.firstSeen = Date.now();
    if (!d.firstSeenDate) d.firstSeenDate = today;
    d.lastSeen = Date.now();
    if (state.stats.opensDate !== today) { state.stats.opensDate = today; state.stats.opensToday = 0; }
    if (d.openedDate !== today) { d.openedDate = today; state.stats.opensToday = (state.stats.opensToday || 0) + 1; }
    if (body.appVersion) d.appVersion = str(body.appVersion, 40);
    if (body.versionCode) d.versionCode = parseInt(body.versionCode, 10) || 0;
    if (body.platform) d.platform = str(body.platform, 30);
    if (body.fcmToken) d.fcmToken = str(body.fcmToken, 256);
    state.devices[deviceId] = d;
    saveState();
    send(res, 200, { ok: true });
  }).catch(() => send(res, 400, { error: 'bad_request' }));
}

function handleFcmToken(req, res) {
  readJson(req, 4096).then(body => {
    const deviceId = str(body && body.deviceId, 80);
    if (!deviceId) return send(res, 400, { error: 'device_required' });
    const token = str(body && body.token, 256);
    const today = new Date().toISOString().slice(0, 10);
    const d = state.devices[deviceId] || { firstSeen: Date.now(), firstSeenDate: today };
    if (!d.firstSeen) d.firstSeen = Date.now();
    if (!d.firstSeenDate) d.firstSeenDate = today;
    d.lastSeen = Date.now();
    if (token) d.fcmToken = token;
    state.devices[deviceId] = d;
    saveState();
    send(res, 200, { ok: true });
  }).catch(() => send(res, 400, { error: 'bad_request' }));
}

function handleSolve(req, res) {
  readJson(req, 16384).then(body => {
    const deviceId = str(body && body.deviceId, 80);
    if (!deviceId) return send(res, 400, { error: 'device_required' });
    const count = Math.max(0, parseInt(body && body.count, 10) || 0);
    const today = new Date().toISOString().slice(0, 10);
    const d = state.devices[deviceId] || { firstSeen: Date.now(), firstSeenDate: today };
    if (!d.firstSeen) d.firstSeen = Date.now();
    if (!d.firstSeenDate) d.firstSeenDate = today;
    d.lastSeen = Date.now();
    if (d.solvedDate !== today) { d.solvedDate = today; d.solvedStages = 0; }
    d.solvedStages = (d.solvedStages || 0) + count;
    state.devices[deviceId] = d;
    if (state.stats.solvedDate !== today) { state.stats.solvedDate = today; state.stats.solvedToday = 0; }
    state.stats.solvedToday = (state.stats.solvedToday || 0) + count;
    saveState();
    send(res, 200, { ok: true });
  }).catch(() => send(res, 400, { error: 'bad_request' }));
}

function handleSiteVisit(req, res) {
  readJson(req, 4096).then(body => {
    const visitorId = str(body && body.visitorId, 80) || 'anon';
    const today = new Date().toISOString().slice(0, 10);
    if (state.stats.siteVisitsDate !== today) { state.stats.siteVisitsDate = today; state.stats.siteVisitsToday = 0; }
    // count unique-ish: increment total always, today once per visitor per day
    state.stats.siteVisits = (state.stats.siteVisits || 0) + 1;
    state.stats.siteVisitsToday = (state.stats.siteVisitsToday || 0) + 1;
    saveState();
    send(res, 200, { ok: true, total: state.stats.siteVisits, today: state.stats.siteVisitsToday });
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
      send(res, 200, { ok: true, token: token }, {
        'Set-Cookie': 'alsher_admin=' + token + '; HttpOnly; SameSite=Lax; Path=/; Max-Age=' + Math.floor(SESSION_TTL / 1000)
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
      stats: state.stats || { downloads: 0, opensToday: 0, opensDate: '', solvedToday: 0, solvedDate: '', siteVisits: 0, siteVisitsToday: 0, siteVisitsDate: '' },
      computed: (function() {
        const now = Date.now();
        const today = new Date().toISOString().slice(0, 10);
        const yday = new Date(Date.now() - 86400000).toISOString().slice(0, 10);
        let activeNow = 0, opensToday = 0, newToday = 0, newYest = 0, solvedToday = 0;
        for (const id in state.devices) {
          const d = state.devices[id];
          if (d.lastSeen && now - d.lastSeen < 5 * 60 * 1000) activeNow++;
          if (d.firstSeenDate === today) newToday++;
          if (d.firstSeenDate === yday) newYest++;
        }
        if (state.stats.opensDate === today) opensToday = state.stats.opensToday || 0;
        if (state.stats.solvedDate === today) solvedToday = state.stats.solvedToday || 0;
        return { activeNow, opensToday, newToday, newYest, solvedToday };
      })(),
      fcmServerKey: state.fcmServerKey || '',
      qr: {
        count: (state.qrProxies || []).length,
        proxies: (state.qrProxies || []).map(maskQrProxy),
        envCount: String(process.env.QR_PROXIES || process.env.QR_PROXY || '').trim() ? 1 : 0,
        lastGood: qrRuntime.lastGood ? maskQrProxy(qrRuntime.lastGood) : ''
      },
      openReports: reports.filter(r => r.status === 'open' && r.needsReply).length
    });
  }

  // Upload APK: raw binary body, headers x-version-code + x-version-name
  if (p === '/admin/api/upload' && req.method === 'POST') {
    let vc = parseInt(req.headers['x-version-code'] || '0', 10) || 0;
    if (vc < 1) vc = (state.app && state.app.versionCode ? state.app.versionCode : 0) + 1;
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
          pushNotification({ title: 'تحديث جديد متوفر', body: 'ALSHER X v' + vn + ' — حدّث التطبيق الآن', kind: 'update' });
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
      if (body.downloadUrl != null) state.app.downloadUrl = str(body.downloadUrl, 500);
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

  if (p === '/admin/api/notify-device' && req.method === 'POST') {
    return readJson(req).then(body => {
      const deviceId = str(body && body.deviceId, 80);
      if (!deviceId) return send(res, 400, { error: 'device_required' });
      const title = str(body && body.title, 120) || 'إشعار';
      const message = str(body && body.body, 1000);
      const n = pushNotification({ title, body: message, kind: body.kind || 'general', targetDevice: deviceId });
      saveState();
      send(res, 200, { ok: true, notification: n });
    });
  }

  if (p === '/admin/api/qr-proxies' && req.method === 'POST') {
    return readJson(req).then(body => {
      const raw = body && body.proxies;
      const arr = Array.isArray(raw) ? raw : String(raw || '').split(/[\s,;]+/);
      const out = [];
      arr.forEach(x => {
        const s = String(x || '').trim();
        if (s && parseQrProxy(s) && out.indexOf(s) < 0) out.push(s);
      });
      state.qrProxies = out.slice(0, QR_MAX_PROXIES);
      qrRuntime.lastGood = '';
      qrRuntime.autoTried = true;
      saveState();
      send(res, 200, { ok: true, count: state.qrProxies.length, proxies: state.qrProxies.map(maskQrProxy) });
    });
  }

  if (p === '/admin/api/qr-proxies/refresh' && req.method === 'POST') {
    return qrRefreshProxies()
      .then(r => send(res, 200, Object.assign({ ok: true, count: (state.qrProxies || []).length, proxies: (state.qrProxies || []).map(maskQrProxy) }, r)))
      .catch(e => send(res, 200, { ok: false, error: String((e && e.message) || 'refresh_failed') }));
  }

  if (p === '/admin/api/fcm-key' && req.method === 'POST') {
    return readJson(req).then(body => {
      const key = str(body && body.key, 500);
      state.fcmServerKey = key;
      saveState();
      send(res, 200, { ok: true });
    });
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

// ---------------------------------------------------------------- Qureo proxy (CORS + Egypt egress)
const QR_HOSTS = ['me-tp.qureo.education', 'me-portal.qureo.education'];
const QR_UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36';
const QR_MAX_PROXIES = 15;
const qrRuntime = { lastGood: '', autoRefreshing: false, autoTried: false };

function parseQrProxy(raw) {
  let s = String(raw || '').trim();
  if (!s) return null;
  const rel = /^relay\+(https?:\/\/[^\s]+)$/i.exec(s);
  if (rel) {
    try { const ru = new URL(rel[1]); return { relay: true, url: ru.toString(), host: ru.hostname, port: ru.port ? parseInt(ru.port, 10) : (ru.protocol === 'https:' ? 443 : 80), user: '', pass: '', secure: ru.protocol === 'https:', raw: s }; }
    catch (e) { return null; }
  }
  let scheme = 'http';
  const m = /^(https?|socks5?):\/\//i.exec(s);
  if (m) { scheme = m[1].toLowerCase(); s = s.slice(m[0].length); }
  if (scheme !== 'http' && scheme !== 'https') return null;
  let user = '', pass = '', hostport = s;
  const at = s.lastIndexOf('@');
  if (at >= 0) {
    const cred = s.slice(0, at);
    hostport = s.slice(at + 1);
    const ci = cred.indexOf(':');
    if (ci >= 0) { user = decodeURIComponent(cred.slice(0, ci)); pass = decodeURIComponent(cred.slice(ci + 1)); }
    else user = decodeURIComponent(cred);
  }
  const parts = hostport.split(':');
  if (parts.length < 2) return null;
  const host = parts[0];
  const port = parseInt(parts[1], 10) || 0;
  if (!host || port < 1 || port > 65535) return null;
  if (!user && parts.length >= 4) { user = parts[2]; pass = parts.slice(3).join(':'); }
  return { host, port, user, pass, secure: scheme === 'https', raw: String(raw || '').trim() };
}

function maskQrProxy(raw) {
  const p = parseQrProxy(raw);
  if (!p) return String(raw || '').slice(0, 80);
  if (p.relay) return 'relay → ' + p.host;
  return (p.secure ? 'https://' : 'http://') + (p.user ? p.user + ':***@' : '') + p.host + ':' + p.port;
}

function getQrProxyList() {
  const out = [], seen = new Set();
  const add = s => { const v = String(s || '').trim(); if (!v || seen.has(v)) return; seen.add(v); out.push(v); };
  String(process.env.QR_PROXIES || process.env.QR_PROXY || '').split(/[\s,;]+/).forEach(add);
  (state.qrProxies || []).forEach(add);
  return out;
}

function qrSerializeCookies(jar) {
  return Object.keys(jar || {}).map(k => k + '=' + jar[k]).join('; ');
}

function qrMergeCookies(jar, setCookieList) {
  (setCookieList || []).forEach(sc => {
    const parts = String(sc).split(';');
    const pair = (parts[0] || '').trim();
    const eq = pair.indexOf('=');
    if (eq <= 0) return;
    const name = pair.slice(0, eq).trim();
    const val = pair.slice(eq + 1).trim();
    if (!name) return;
    let del = false;
    for (let i = 1; i < parts.length; i++) {
      const a = parts[i].trim().toLowerCase();
      if (a === 'max-age=0' || a.indexOf('max-age=-') === 0) { del = true; break; }
    }
    if (del) delete jar[name]; else jar[name] = val;
  });
  return jar;
}

function qrWithTimeout(promise, ms, label) {
  return new Promise((resolve, reject) => {
    let done = false;
    const timer = setTimeout(() => { if (!done) { done = true; reject(new Error(label || 'timeout')); } }, ms);
    promise.then(v => { if (!done) { done = true; clearTimeout(timer); resolve(v); } }, e => { if (!done) { done = true; clearTimeout(timer); reject(e); } });
  });
}

function qrConnectProxy(proxy, host, port, timeoutMs) {
  return new Promise((resolve, reject) => {
    const socket = net.connect(proxy.port, proxy.host);
    let done = false;
    const finish = (err, sock) => {
      if (done) return;
      done = true;
      if (err) { try { socket.destroy(); } catch (e) {} reject(err); }
      else resolve(sock);
    };
    socket.setTimeout(timeoutMs, () => finish(new Error('proxy_timeout')));
    socket.on('error', e => finish(e));
    socket.on('connect', () => {
      let req = 'CONNECT ' + host + ':' + port + ' HTTP/1.1\r\nHost: ' + host + ':' + port + '\r\n';
      if (proxy.user || proxy.pass) {
        req += 'Proxy-Authorization: Basic ' + Buffer.from((proxy.user || '') + ':' + (proxy.pass || '')).toString('base64') + '\r\n';
      }
      req += '\r\n';
      socket.write(req);
      let buf = '';
      const onData = d => {
        buf += d.toString('latin1');
        const idx = buf.indexOf('\r\n\r\n');
        if (idx < 0) { if (buf.length > 8192) finish(new Error('proxy_bad_response')); return; }
        socket.removeListener('data', onData);
        const line = buf.split('\r\n')[0] || '';
        const mm = /^HTTP\/\d(?:\.\d)?\s+(\d{3})/.exec(line);
        const code = mm ? parseInt(mm[1], 10) : 0;
        if (code !== 200) return finish(new Error('proxy_connect_' + code));
        socket.setTimeout(0);
        finish(null, socket);
      };
      socket.on('data', onData);
    });
  });
}

function qrRelayRequest(relayUrl, urlStr, method, headers, body, responseTimeoutMs) {
  return new Promise((resolve, reject) => {
    let ru;
    try { ru = new URL(relayUrl); } catch (e) { return reject(new Error('bad_relay_url')); }
    const mod = ru.protocol === 'http:' ? http : https;
    const payload = Buffer.from(JSON.stringify({ method: method, url: urlStr, headers: headers, body: body || null }));
    const req = mod.request({
      hostname: ru.hostname,
      port: ru.port ? parseInt(ru.port, 10) : (ru.protocol === 'http:' ? 80 : 443),
      path: ru.pathname + ru.search,
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Content-Length': payload.length, 'Accept': 'application/json', 'User-Agent': QR_UA },
      timeout: responseTimeoutMs
    }, res => {
      const chunks = [];
      let size = 0;
      res.on('data', c => {
        size += c.length;
        if (size > 8 * 1024 * 1024) { req.destroy(new Error('too_large')); return; }
        chunks.push(c);
      });
      res.on('end', () => {
        let j;
        try { j = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch (e) { return reject(new Error('relay_bad_response')); }
        if (!j || typeof j.status !== 'number') return reject(new Error('relay_error'));
        const h = {};
        const src = j.headers || {};
        Object.keys(src).forEach(k => { if (src[k]) h[k.toLowerCase()] = src[k]; });
        if (Array.isArray(j.setCookie) && j.setCookie.length) h['set-cookie'] = j.setCookie;
        else if (Array.isArray(src['set-cookie'])) h['set-cookie'] = src['set-cookie'];
        resolve({ status: j.status, headers: h, body: typeof j.body === 'string' ? j.body : '' });
      });
      res.on('error', reject);
    });
    req.on('timeout', () => req.destroy(new Error('relay_timeout')));
    req.on('error', reject);
    req.write(payload);
    req.end();
  });
}

function qrRequestOnce(urlStr, method, headers, body, proxy, connectTimeoutMs, responseTimeoutMs) {
  return new Promise((resolve, reject) => {
    let u;
    try { u = new URL(urlStr); } catch (e) { return reject(new Error('bad_url')); }
    if (proxy && proxy.relay) { qrRelayRequest(proxy.url, urlStr, method, headers, body, responseTimeoutMs).then(resolve, reject); return; }
    const start = createConnection => {
      const reqOpts = {
        host: u.hostname,
        port: 443,
        path: u.pathname + u.search,
        method: method,
        headers: headers,
        agent: false,
        createConnection: createConnection || undefined
      };
      const req = https.request(reqOpts, res => {
        const chunks = [];
        let size = 0;
        res.on('data', c => {
          size += c.length;
          if (size > 6 * 1024 * 1024) { req.destroy(new Error('too_large')); return; }
          chunks.push(c);
        });
        res.on('end', () => resolve({ status: res.statusCode || 0, headers: res.headers, body: Buffer.concat(chunks).toString('utf8') }));
        res.on('error', reject);
      });
      req.setTimeout(responseTimeoutMs, () => req.destroy(new Error('timeout')));
      req.on('error', reject);
      if (body) req.write(body);
      req.end();
    };
    if (!proxy) return start(null);
    qrConnectProxy(proxy, u.hostname, 443, connectTimeoutMs)
      .then(socket => {
        start(() => tls.connect({ socket: socket, servername: u.hostname }));
      })
      .catch(reject);
  });
}

async function qrRequest(opts, proxy, connectTimeoutMs, responseTimeoutMs) {
  const jar = {};
  if (opts.cookies && typeof opts.cookies === 'object') {
    for (const k in opts.cookies) {
      const v = opts.cookies[k];
      if (typeof v === 'string' && k.length <= 128) jar[k] = v;
    }
  }
  let curUrl = String(opts.url || '');
  let curMethod = String(opts.method || 'GET').toUpperCase();
  if (['GET', 'POST', 'PUT', 'DELETE', 'PATCH'].indexOf(curMethod) < 0) curMethod = 'GET';
  let curBody = (opts.body == null || opts.body === '') ? null : String(opts.body).slice(0, 300000);
  const cms = connectTimeoutMs || 8000;
  const rms = responseTimeoutMs || 25000;
  let debug = '';
  let lastRes = null;
  for (let i = 0; i <= 10; i++) {
    let u;
    try { u = new URL(curUrl); } catch (e) { throw new Error('bad_url'); }
    if (u.protocol !== 'https:' || QR_HOSTS.indexOf(u.hostname) < 0) throw new Error('host_not_allowed');
    const headers = {
      'Accept': '*/*',
      'Accept-Encoding': 'identity',
      'Content-Type': 'application/json',
      'Origin': 'https://' + u.hostname,
      'Referer': 'https://' + u.hostname + '/',
      'User-Agent': QR_UA,
      'X-Requested-With': 'mark.via.gp'
    };
    const cookieStr = qrSerializeCookies(jar);
    if (cookieStr) headers['Cookie'] = cookieStr;
    const hasBody = curBody != null;
    if (hasBody) headers['Content-Length'] = Buffer.byteLength(curBody);
    const res = await qrWithTimeout(qrRequestOnce(curUrl, curMethod, headers, hasBody ? curBody : null, proxy, cms, rms), cms + rms + 4000, 'qr_hard_timeout');
    lastRes = res;
    if (res.headers['set-cookie']) qrMergeCookies(jar, res.headers['set-cookie']);
    const loc = res.headers.location;
    if (res.status >= 300 && res.status < 400 && loc) {
      const locStr = String(loc);
      const nextUrl = /^https?:\/\//i.test(locStr) ? locStr : (locStr.charAt(0) === '/' ? u.origin + locStr : new URL(locStr, curUrl).toString());
      debug += 'R' + i + '[' + res.status + ']';
      curUrl = nextUrl;
      if (res.status === 301 || res.status === 302 || res.status === 303) { curMethod = 'GET'; curBody = null; }
      continue;
    }
    break;
  }
  const body0 = lastRes ? lastRes.body : '';
  const lower = body0.toLowerCase();
  const xc = String((lastRes && lastRes.headers['x-cache']) || '').toLowerCase();
  const countryBlock = !!lastRes && lastRes.status === 403 && (xc.indexOf('error from cloudfront') >= 0 || lower.indexOf('block access from your country') >= 0 || lower.indexOf('cloudfront distribution is configured') >= 0);
  return { status: lastRes ? lastRes.status : 0, body: body0, debug: debug, countryBlock: countryBlock, cookies: jar };
}

async function qrRequestSmart(opts) {
  let ordered = getQrProxyList().map(parseQrProxy).filter(Boolean);
  if (qrRuntime.lastGood) {
    const i = ordered.findIndex(p => p.raw === qrRuntime.lastGood);
    if (i > 0) { const g = ordered.splice(i, 1)[0]; ordered.unshift(g); }
  }
  for (let i = ordered.length - 1; i > 0; i--) {
    if (i === 0) break;
    const j = 1 + Math.floor(Math.random() * i);
    const tmp = ordered[i]; ordered[i] = ordered[j]; ordered[j] = tmp;
  }
  ordered = ordered.slice(0, 6);
  const deadline = Date.now() + 40000;
  let blocked = null;
  let lastErr = null;
  for (let k = 0; k < ordered.length; k++) {
    const remain = deadline - Date.now();
    if (remain < 4000) break;
    try {
      const r = await qrRequest(opts, ordered[k], Math.min(8000, remain), Math.min(25000, remain));
      if (r.status !== 0 && !r.countryBlock) { qrRuntime.lastGood = ordered[k].raw; return r; }
      if (r.countryBlock) blocked = r;
      else lastErr = new Error('proxy_status_' + r.status);
    } catch (e) { lastErr = e; }
  }
  try {
    const r = await qrRequest(opts, null, 8000, 25000);
    if (r.countryBlock && blocked) return blocked;
    return r;
  } catch (e) {
    if (blocked) return blocked;
    throw (lastErr || e);
  }
}

function qrHttpGetText(urlStr, timeoutMs) {
  return new Promise((resolve, reject) => {
    const go = (u, depth) => {
      const req = https.get(u, { headers: { 'User-Agent': QR_UA, 'Accept': '*/*' } }, res => {
        if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location && depth < 3) {
          res.resume();
          const loc = String(res.headers.location);
          const next = /^https?:\/\//i.test(loc) ? loc : new URL(loc, u).toString();
          return go(next, depth + 1);
        }
        let data = '';
        res.setEncoding('utf8');
        res.on('data', c => { if (data.length < 400000) data += c; });
        res.on('end', () => resolve(data));
        res.on('error', reject);
      });
      req.setTimeout(timeoutMs, () => req.destroy(new Error('timeout')));
      req.on('error', reject);
    };
    try { go(urlStr, 0); } catch (e) { reject(e); }
  });
}

async function qrFreeProxyCandidates() {
  const urls = [
    'https://raw.githubusercontent.com/proxifly/free-proxy-list/main/proxies/countries/EG/data.txt',
    'https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&country=eg&protocol=http&proxy_format=protocolipport&format=text',
    'https://proxylist.geonode.com/api/proxy-list?limit=100&page=1&sort_by=lastChecked&sort_type=desc&country=EG'
  ];
  const texts = await Promise.all(urls.map(u => qrHttpGetText(u, 15000).catch(() => '')));
  const found = [], seen = new Set();
  const add = s => {
    const v = String(s || '').trim();
    if (!v || seen.has(v)) return;
    const p = parseQrProxy(v);
    if (!p) return;
    seen.add(v);
    found.push('http://' + p.host + ':' + p.port);
  };
  texts.forEach((txt, idx) => {
    if (!txt) return;
    if (idx === 2) {
      const re = /"ip"\s*:\s*"([^"]+)"[\s\S]{0,400}?"port"\s*:\s*"(\d+)"/g;
      let m;
      while ((m = re.exec(txt))) add(m[1] + ':' + m[2]);
      return;
    }
    txt.split(/[\r\n\s]+/).forEach(line => {
      const m = /^(?:https?:\/\/)?((?:\d{1,3}\.){3}\d{1,3}):(\d{2,5})(?::\S+)?$/.exec(line.trim());
      if (m) add(m[1] + ':' + m[2]);
    });
  });
  return found.slice(0, 80);
}

async function qrTestProxy(raw) {
  const p = parseQrProxy(raw);
  if (!p) return false;
  try {
    const r = await qrWithTimeout(qrRequest({ method: 'GET', url: 'https://me-tp.qureo.education/api/study/sections/5', body: null, cookies: {} }, p, 5000, 10000), 18000, 'test_timeout');
    return r.status !== 0 && !r.countryBlock;
  } catch (e) { return false; }
}

async function qrRefreshProxies() {
  if (qrRuntime.autoRefreshing) return { tested: 0, working: 0, busy: true };
  qrRuntime.autoRefreshing = true;
  try {
    const cands = await qrWithTimeout(qrFreeProxyCandidates(), 30000, 'list_timeout').catch(() => []);
    const working = [];
    let idx = 0;
    const stopAt = Date.now() + 75000;
    const worker = async () => {
      while (idx < cands.length && working.length < QR_MAX_PROXIES && Date.now() < stopAt) {
        const c = cands[idx++];
        const ok = await qrTestProxy(c);
        if (ok && working.indexOf(c) < 0) working.push(c);
      }
    };
    await Promise.all(Array.from({ length: 16 }, worker));
    if (working.length) {
      state.qrProxies = working.slice(0, QR_MAX_PROXIES);
      saveState();
      qrRuntime.lastGood = working[0];
    }
    return { tested: cands.length, working: working.length };
  } finally {
    qrRuntime.autoRefreshing = false;
    qrRuntime.autoTried = true;
  }
}

function handleQr(req, res) {
  return readJson(req, 1024 * 1024).then(async body => {
    if (!body) return send(res, 400, { error: 'bad_json' });
    const method = String(body.method || 'GET').toUpperCase();
    const url = String(body.url || '');
    let u;
    try { u = new URL(url); } catch (e) { return send(res, 400, { error: 'bad_url' }); }
    if (u.protocol !== 'https:' || QR_HOSTS.indexOf(u.hostname) < 0) return send(res, 400, { error: 'host_not_allowed' });
    if (body.body != null && String(body.body).length > 300000) return send(res, 413, { error: 'body_too_large' });
    try {
      const out = await qrRequestSmart({ method: method, url: url, body: body.body, cookies: body.cookies });
      if (out.countryBlock && !getQrProxyList().length && !qrRuntime.autoTried) {
        qrRuntime.autoTried = true;
        qrRefreshProxies().catch(() => {});
      }
      return send(res, 200, { status: out.status, body: out.body, debug: out.debug, countryBlock: out.countryBlock, cookies: out.cookies });
    } catch (e) {
      const msg = String((e && e.message) || 'proxy_error');
      return send(res, 200, { status: 0, body: JSON.stringify({ error: msg }), debug: '', countryBlock: false, cookies: body.cookies || {} });
    }
  }).catch(() => { try { send(res, 400, { error: 'bad_request' }); } catch (e) {} });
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
    if (p === '/api/fcm-token' && req.method === 'POST') return handleFcmToken(req, res);
    if (p === '/api/solve' && req.method === 'POST') return handleSolve(req, res);
    if (p === '/api/qr' && req.method === 'POST') return handleQr(req, res);
    if (p === '/api/qr/status' && req.method === 'GET') {
      return send(res, 200, {
        proxies: getQrProxyList().length,
        lastGood: qrRuntime.lastGood ? maskQrProxy(qrRuntime.lastGood) : '',
        refreshing: qrRuntime.autoRefreshing
      });
    }
    if (p === '/api/visit' && req.method === 'POST') return handleSiteVisit(req, res);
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
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Cairo:wght@400;700;900&display=swap">
<title>ALSHER X — لوحة التحكم</title>
<style>
*{box-sizing:border-box}
:root{--card:rgba(15,23,42,.78);--border:rgba(0,242,254,.22);--border2:rgba(148,163,184,.16);--cyan:#22d3ee;--cyan2:#00f2fe;--muted:#94a3b8;--text:#e2e8f0}
html,body{margin:0}
body{font-family:'Cairo',system-ui,Tahoma,Arial,sans-serif;background:radial-gradient(circle at 20% 0%,#0c2544 0%,#04101f 45%,#020617 100%);color:var(--text);min-height:100vh;font-size:16px}
.wrap{max-width:1240px;margin:0 auto;padding:24px 18px 90px}
h1{font-size:30px;margin:6px 0;font-weight:900}
.cyan{color:var(--cyan2);text-shadow:0 0 18px rgba(0,242,254,.35)}
.muted{color:var(--muted);font-size:14px}
.card{background:linear-gradient(180deg,rgba(15,23,42,.78),rgba(2,6,23,.62));border:1px solid var(--border);border-radius:26px;padding:22px;margin-top:18px;backdrop-filter:blur(16px);box-shadow:0 18px 60px rgba(0,0,0,.45)}
.row{display:flex;gap:12px;align-items:center;flex-wrap:wrap}
.grow{flex:1;min-width:0}
input,textarea,select{width:100%;background:rgba(2,6,23,.6);border:1px solid var(--border2);color:#f1f5f9;border-radius:16px;padding:14px 16px;font-family:inherit;font-size:16px}
input:focus,textarea:focus,select:focus{outline:none;border-color:var(--cyan2);box-shadow:0 0 0 4px rgba(0,242,254,.12)}
button{border:0;cursor:pointer;border-radius:16px;padding:14px 22px;font-weight:800;font-size:16px;font-family:inherit;color:#fff;background:linear-gradient(135deg,#00c6ff,#2563eb);box-shadow:0 10px 28px rgba(0,198,255,.28)}
button:hover{filter:brightness(1.08)}
button:active{transform:translateY(1px)}
button.ghost{background:rgba(148,163,184,.12);color:#cbd5e1;box-shadow:none;border:1px solid var(--border2)}
button.danger{background:rgba(239,68,68,.16);color:#fca5a5;box-shadow:none;border:1px solid rgba(239,68,68,.25)}
button.small{padding:9px 16px;font-size:14px;border-radius:12px}
.hidden{display:none !important}
.msg{padding:12px 16px;border-radius:14px;margin-top:14px;font-weight:700;font-size:15px}
.msg.ok{background:rgba(16,185,129,.14);color:#6ee7b7;border:1px solid rgba(16,185,129,.25)}
.msg.err{background:rgba(239,68,68,.14);color:#fca5a5;border:1px solid rgba(239,68,68,.25)}
.stat{display:grid;grid-template-columns:repeat(4,1fr);gap:14px}
.stat .box{background:linear-gradient(180deg,rgba(2,6,23,.7),rgba(2,6,23,.4));border:1px solid var(--border2);border-radius:20px;padding:20px;text-align:center}
.stat .num{font-size:34px;font-weight:900;color:var(--cyan2)}
.stat .lbl{font-size:13px;color:var(--muted);font-weight:700;margin-top:6px}
@media (max-width:900px){.stat{grid-template-columns:1fr 1fr}}
@media (max-width:520px){.stat{grid-template-columns:1fr}}
.bubble{max-width:90%;padding:12px 16px;border-radius:18px;font-size:15px;line-height:1.7;white-space:pre-wrap;word-break:break-word;margin-top:8px}
.bubble.user{background:rgba(30,41,59,.9);border:1px solid rgba(148,163,184,.2)}
.bubble.admin{background:rgba(0,242,254,.12);border:1px solid rgba(0,242,254,.3);margin-right:auto}
.bar{height:14px;border-radius:999px;background:rgba(2,6,23,.75);overflow:hidden;border:1px solid rgba(255,255,255,.08);margin-top:12px}
.bar>div{height:100%;width:0%;border-radius:999px;background:linear-gradient(90deg,#00f2fe,#4facfe,#7c3aed);transition:width .2s}
.chat-thread{background:rgba(2,6,23,.55);border:1px solid var(--border2);border-radius:20px;padding:16px;max-height:340px;overflow-y:auto}
.chat-input{display:flex;gap:10px;margin-top:10px}
.chat-input textarea{flex:1;min-height:56px;resize:vertical}
.report-card{background:linear-gradient(180deg,rgba(2,6,23,.62),rgba(2,6,23,.4));border:1px solid var(--border2);border-radius:22px;padding:18px;margin-top:16px}
.badge{display:inline-block;padding:5px 12px;border-radius:999px;font-size:12px;font-weight:900}
.badge.open{background:rgba(245,158,11,.16);color:#fbbf24;border:1px solid rgba(245,158,11,.25)}
.badge.closed{background:rgba(148,163,184,.16);color:#cbd5e1;border:1px solid rgba(148,163,184,.25)}
.circle{width:96px;height:96px}
.circle svg{transform:rotate(-90deg)}
.circle .bg{fill:none;stroke:rgba(255,255,255,.08);stroke-width:8}
.circle .fg{fill:none;stroke:#22d3ee;stroke-width:8;stroke-linecap:round;transition:stroke-dashoffset .2s}
/* home grid */
.home{display:grid;grid-template-columns:1fr 1fr;gap:18px;max-width:520px;margin:40px auto 0}
.tile{aspect-ratio:1/1;border-radius:28px;background:linear-gradient(135deg,rgba(0,198,255,.18),rgba(124,58,237,.18));border:1px solid var(--border);display:flex;flex-direction:column;align-items:center;justify-content:center;gap:12px;cursor:pointer;transition:transform .15s,box-shadow .15s}
.tile:hover{transform:translateY(-4px);box-shadow:0 20px 50px rgba(0,198,255,.25)}
.tile .icon{font-size:56px}
.tile .lbl{font-size:20px;font-weight:900}
@media (max-width:520px){.home{gap:12px;max-width:100%}.tile .icon{font-size:44px}.tile .lbl{font-size:17px}}
.back{display:inline-flex;align-items:center;gap:8px;background:rgba(148,163,184,.12);color:#cbd5e1;border:1px solid var(--border2);padding:10px 18px;border-radius:999px;cursor:pointer;font-weight:700;font-size:15px;margin-bottom:12px}
.back:hover{background:rgba(148,163,184,.2)}
@media (max-width:640px){.wrap{padding:16px 12px 80px}h1{font-size:24px}}
</style>
</head>
<body>
<div class="wrap">
  <div id="jserr" style="display:none;position:fixed;top:0;left:0;right:0;background:#ef4444;color:#fff;padding:12px;font-family:monospace;font-size:13px;z-index:9999;white-space:pre-wrap;"></div>
<script>window.onerror=function(m,s,l,c,e){var d=document.getElementById('jserr');if(d){d.style.display='block';d.textContent='JS ERROR: '+m+' (line '+l+')';}return false;};</script>
<div id="loginView">
    <div class="card" style="margin-top:80px;text-align:center;max-width:460px;margin-left:auto;margin-right:auto;">
      <div style="width:80px;height:80px;border-radius:24px;margin:0 auto 14px;display:flex;align-items:center;justify-content:center;background:linear-gradient(135deg,#00c6ff,#2563eb);box-shadow:0 12px 34px rgba(0,198,255,.35);">
        <span style="font-size:38px;font-weight:900;color:#fff;">X</span>
      </div>
      <h1>ALSHER <span class="cyan">X</span></h1>
      <div class="muted">لوحة تحكم التطبيق</div>
      <form id="loginForm" style="margin-top:22px;text-align:right;">
        <label>كلمة المرور</label>
        <input id="loginPass" type="password" placeholder="كلمة مرور اللوحة" autocomplete="current-password">
        <button type="button" style="width:100%;margin-top:18px;" onclick="doLogin(event)">دخول</button>
        <div id="loginMsg" class="msg err hidden"></div>
      </form>
    </div>
  </div>

  <div id="mainView" class="hidden">
    <div class="row">
      <h1 class="grow">ALSHER <span class="cyan">X</span></h1>
      <button class="ghost" id="logoutBtn">خروج</button>
    </div>
    <div id="content"></div>
  </div>
</div>

<script>
var page = 'home';
var upEditing = false;
var showFullLink = false;
var st = null;
var adminPw = '';
try { adminPw = sessionStorage.getItem('alsher_pw') || ''; } catch (e) { adminPw = ''; }
var refreshTimer = null;

function esc(s){ return String(s==null?'':s).replace(/[&<>"\\\\]/g, function(c){ return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]; }); }

function api(method, path, body){
  var headers = body ? {'Content-Type':'application/json'} : {};
  if (adminPw) headers['x-admin-password'] = adminPw;
  return fetch(path, {method:method, credentials:'same-origin', headers:headers, body: body ? JSON.stringify(body) : undefined})
    .then(function(r){ return r.json().catch(function(){return {};}).then(function(j){ if(!r.ok) throw new Error(j.error || ('HTTP '+r.status)); return j; }); });
}

function showLogin(){ document.getElementById('loginView').classList.remove('hidden'); document.getElementById('mainView').classList.add('hidden'); if(refreshTimer){clearInterval(refreshTimer);refreshTimer=null;} }
function showMain(){ document.getElementById('loginView').classList.add('hidden'); document.getElementById('mainView').classList.remove('hidden'); if(!refreshTimer) refreshTimer = setInterval(load, 3000); }

function doLogin(e){
  if(e) e.preventDefault();
  var pass = document.getElementById('loginPass').value.trim();
  var msg = document.getElementById('loginMsg');
  msg.classList.add('hidden');
  if(!pass) return;
  api('POST','/admin/api/login',{password:pass}).then(function(j){
    adminPw = pass;
    try { sessionStorage.setItem('alsher_pw', adminPw); } catch(e){}
    document.getElementById('loginPass').value = '';
    load();
  }).catch(function(err){
    msg.textContent = (err.message==='wrong_password') ? 'كلمة المرور غير صحيحة' : ('خطأ: '+err.message);
    msg.classList.remove('hidden');
  });
}
function doLogout(){
  try { sessionStorage.removeItem('alsher_pw'); } catch(e){}
  adminPw = '';
  st = null; showLogin();
}

function load(){
  return api('GET','/admin/api/state').then(function(data){
    st = data;
    showMain();
    // do not re-render while typing (keyboard fix)
    var ae = document.activeElement;
    var typing = ae && (ae.tagName === 'INPUT' || ae.tagName === 'TEXTAREA' || ae.tagName === 'SELECT');
    if (page === 'updates' && upEditing) typing = true;
    if (!typing) render();
  }).catch(function(err){
    console.error('load error:', err && err.message);
    st = null; showLogin();
  });
}

function render(){
  if(!st) return;
  var c = document.getElementById('content');
  if(page==='home') c.innerHTML = renderHome();
  else if(page==='updates') c.innerHTML = renderUpdates();
  else if(page==='notifs') c.innerHTML = renderNotifs();
  else if(page==='reports') c.innerHTML = renderReports();
  else if(page==='settings') c.innerHTML = renderSettings();
  bindEvents();
}

function backBtn(){ return '<button class="back" onclick="goHome()">← رجوع</button>'; }

function goHome(){ page='home'; upEditing=false; render(); }
function goUpdates(){ page='updates'; upEditing=false; render(); }
function goNotifs(){ page='notifs'; render(); }
function goReports(){ page='reports'; render(); }
function goSettings(){ page='settings'; render(); }
function renderHome(){
  var html = '';
  html += '<div class="home">';
  html += '<div class="tile" onclick="goUpdates()"><div class="icon">📦</div><div class="lbl">التحديثات</div></div>';
  html += '<div class="tile" onclick="goNotifs()"><div class="icon">🔔</div><div class="lbl">الإشعارات</div></div>';
  html += '<div class="tile" onclick="goReports()"><div class="icon">💬</div><div class="lbl">البلاغات</div></div>';
  html += '<div class="tile" onclick="goSettings()"><div class="icon">⚙️</div><div class="lbl">الإعدادات</div></div>';
  html += '</div>';
  return html;
}

function renderUpdates(){
  var a = (st && st.app) ? st.app : {};
  var html = backBtn();
  html += '<div class="card"><div class="row"><b style="font-size:20px;">النسخة الحالية على الخادم</b></div>';
  html += '<div style="margin-top:12px;font-size:18px;">'+(a.hasApk ? ('الإصدار: <b>'+esc(a.versionName)+'</b> (code '+esc(a.versionCode)+') — '+esc(Math.round((a.size||0)/1024/1024*10)/10)+' MB') : 'لا يوجد APK')+'</div>';
  if(a.downloadUrl){
    var full = a.downloadUrl;
    var short = full.length>48 ? (full.slice(0,24)+'…'+full.slice(-12)) : full;
    html += '<div class="muted" style="margin-top:6px;">رابط مباشر: '+esc(showFullLink?full:short)+'</div>';
    if(full.length>48) html += '<button class="ghost small" style="margin-top:6px;" onclick="showFullLink=!showFullLink;render();">'+(showFullLink?'إخفاء':'عرض الرابط كامل')+'</button>';
  }
  html += '</div>';

  html += '<div class="card"><b style="font-size:20px;">رفع تحديث جديد (APK)</b>';
  html += '<label>رقم الإصدار</label>';
  html += '<input id="upVn" type="text" placeholder="مثال: 1.6" value="'+esc(a.versionName||'')+'" oninput="upEditing=true">';
  html += '<label>ملاحظات</label>';
  html += '<textarea id="upNotes" placeholder="إصلاحات وتحسينات" oninput="upEditing=true">'+esc(a.notes||'')+'</textarea>';
  html += '<div style="display:flex;justify-content:center;margin-top:12px;">';
  html += '<div style="position:relative;width:200px;height:200px;">';
  html += '<svg width="200" height="200" style="position:absolute;top:0;left:0;transform:rotate(-90deg);"><circle class="bg" cx="100" cy="100" r="92" fill="none" stroke="rgba(148,163,184,.15)" stroke-width="6"/><circle class="fg" id="upCircle" cx="100" cy="100" r="92" fill="none" stroke="var(--accent)" stroke-width="6" stroke-dasharray="578" stroke-dashoffset="578" stroke-linecap="round"/></svg>';
  html += '<div id="upDrop" onclick="triggerUpload()" style="position:absolute;top:10px;left:10px;width:180px;height:180px;border:2px dashed var(--border2);border-radius:14px;display:flex;flex-direction:column;align-items:center;justify-content:center;cursor:pointer;background:rgba(2,6,23,.5);text-align:center;">';
  html += '<div style="font-size:18px;font-weight:800;">ALSHER X</div>';
  html += '<div style="margin-top:6px;font-size:13px;color:var(--muted);">ارفع APK هنا</div>';
  html += '<div id="upFileName" style="margin-top:6px;font-size:11px;color:var(--muted);max-width:160px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">لم يتم اختيار ملف</div>';
  html += '<div id="upPct" style="margin-top:8px;font-size:22px;font-weight:900;">0%</div>';
  html += '</div></div></div>';
  html += '<div class="muted" id="upStatus" style="text-align:center;margin-top:8px;">0 / 0 ميجا</div>';
  html += '<div class="bar" style="margin-top:8px;"><div id="upBar"></div></div>';
  html += '<input id="upFile" type="file" accept=".apk" style="display:none;" onchange="onFileSelected()">';
  html += '<button id="upBtn" style="width:100%;margin-top:14px;" onclick="doUpload()">رفع ونشر</button>';
  html += '<div id="upMsg"></div></div>';

  html += '<div class="card"><b style="font-size:20px;">رابط APK مباشر (بدون رفع)</b>';
  html += '<label>رابط التحميل</label>';
  html += '<input id="dlUrl" type="text" placeholder="https://example.com/app.apk" value="'+esc(a.downloadUrl||'')+'">';
  html += '<button style="width:100%;margin-top:12px;" onclick="saveDlUrl()">حفظ الرابط</button>';
  html += '<div id="dlMsg"></div></div>';
  return html;
}

function triggerUpload(){ document.getElementById('upFile').click(); }
function onFileSelected(){
  upEditing = true;
  var f = document.getElementById('upFile').files[0];
  if(f){ document.getElementById('upFileName').textContent = f.name; }
}
function doUpload(){
  var a = (st && st.app) ? st.app : {};
  var vc = (a.versionCode||0)+1;
  var vn = document.getElementById('upVn').value.trim() || String(vc);
  var notes = document.getElementById('upNotes').value.trim();
  var f = document.getElementById('upFile').files[0];
  var msg = document.getElementById('upMsg');
  var btn = document.getElementById('upBtn');
  msg.className = 'msg hidden';
  if(!f){ msg.className='msg err'; msg.textContent='اختر ملف APK أولاً'; return; }
  if(vc<1){ msg.className='msg err'; msg.textContent='اكتب رقم إصدار صحيح'; return; }
  btn.disabled = true;
  var xhr = new XMLHttpRequest();
  xhr.open('POST','/admin/api/upload');
  xhr.setRequestHeader('x-version-code',String(vc));
  xhr.setRequestHeader('x-version-name',encodeURIComponent(vn));
  if(adminPw) xhr.setRequestHeader('x-admin-password',adminPw);
  var circumference = 2*Math.PI*92;
  xhr.upload.onprogress = function(e){
    if(e.lengthComputable){
      var p = Math.round(e.loaded/e.total*100);
      document.getElementById('upBar').style.width = p+'%';
      document.getElementById('upCircle').style.strokeDashoffset = circumference*(1-p/100);
      document.getElementById('upPct').textContent = p+'%';
      document.getElementById('upStatus').textContent = (e.loaded/1024/1024).toFixed(1)+' / '+(e.total/1024/1024).toFixed(1)+' ميجا';
    }
  };
  xhr.onload = function(){
    btn.disabled = false;
    if(xhr.status>=200 && xhr.status<300){
      upEditing = false;
      api('POST','/admin/api/update-info',{notes:notes,versionName:vn}).then(function(){ load(); }).catch(function(){});
      msg.className='msg ok'; msg.textContent='تم رفع التحديث ✅';
    } else {
      msg.className='msg err'; msg.textContent='فشل الرفع: '+xhr.status;
    }
  };
  xhr.onerror = function(){ btn.disabled=false; msg.className='msg err'; msg.textContent='خطأ في الشبكة'; };
  xhr.send(f);
}
function saveDlUrl(){
  var url = document.getElementById('dlUrl').value.trim();
  api('POST','/admin/api/update-info',{downloadUrl:url}).then(function(){ load(); var m=document.getElementById('dlMsg'); m.className='msg ok'; m.textContent='تم حفظ الرابط ✅'; }).catch(function(e){ var m=document.getElementById('dlMsg'); m.className='msg err'; m.textContent='خطأ: '+e.message; });
}

function renderNotifs(){
  var ns = (st && st.notifications) ? st.notifications : [];
  var html = backBtn();
  html += '<div class="card"><b style="font-size:20px;">إرسال إشعار للجميع</b>';
  html += '<label>العنوان</label><input id="notifTitle">';
  html += '<label>النص</label><textarea id="notifBody"></textarea>';
  html += '<button style="margin-top:14px;" onclick="sendNotif()">إرسال</button>';
  html += '<div id="notifMsg"></div></div>';
  html += '<div class="card"><b style="font-size:20px;">الإشعارات السابقة</b>';
  if(ns.length===0) html += '<div class="muted" style="margin-top:10px;">لا توجد إشعارات</div>';
  for(var i=0;i<ns.length;i++){
    html += '<div style="padding:12px 0;border-bottom:1px dashed rgba(148,163,184,.18);">';
    html += '<b style="font-size:17px;">'+esc(ns[i].title)+'</b><div class="muted">'+esc(ns[i].body)+'</div>';
    html += '<button class="ghost small" style="margin-top:8px;" data-del="'+ns[i].id+'">حذف</button>';
    html += '</div>';
  }
  html += '</div>';
  return html;
}
function sendNotif(){
  var t = document.getElementById('notifTitle').value.trim();
  var b = document.getElementById('notifBody').value.trim();
  if(!t||!b) return;
  api('POST','/admin/api/notification',{title:t,body:b}).then(function(){ load(); }).catch(function(e){ alert(e.message); });
}
function delNotif(id){ api('DELETE','/admin/api/notification/'+id,{}).then(function(){ load(); }).catch(function(e){ alert(e.message); }); }

function renderReports(){
  var rs = (st && st.reports) ? st.reports : [];
  var html = backBtn();
  if(rs.length===0) return html + '<div class="card"><b style="font-size:20px;">البلاغات</b><div class="muted" style="margin-top:10px;">لا توجد بلاغات</div></div>';
  html += '<div class="card"><b style="font-size:20px;">البلاغات</b>';
  for(var i=0;i<rs.length;i++){
    var r = rs[i];
    html += '<div class="report-card">';
    html += '<div class="row"><b style="font-size:18px;">'+esc(r.name||r.studentId||r.deviceId)+'</b><span class="badge '+(r.status==='closed'?'closed':'open')+'">'+esc(r.status==='closed'?'مغلق':'مفتوح')+'</span><span class="muted">'+esc(r.type)+'</span></div>';
    html += '<div class="muted" style="margin-top:6px;">'+esc(r.message)+'</div>';
    html += '<div class="muted" style="margin-top:4px;font-size:12px;">device: '+esc(r.deviceId)+'</div>';
    html += '<div class="chat-thread" style="margin-top:12px;">';
    html += '<div class="bubble user">'+esc(r.message)+'</div>';
    var reps = r.replies||[];
    for(var j=0;j<reps.length;j++){
      var x = reps[j];
      html += '<div class="bubble '+(x.from==='admin'?'admin':'user')+'">'+(x.from==='admin'?'<span style="font-size:11px;font-weight:900;color:#6ee7b7;display:block;margin-bottom:4px;">الإدارة</span>':'<span style="font-size:11px;font-weight:900;color:#cbd5e1;display:block;margin-bottom:4px;">المستخدم</span>')+esc(x.text||'')+'</div>';
    }
    html += '</div>';
    html += '<div class="chat-input"><textarea id="replyText_'+esc(r.id)+'" placeholder="اكتب رداً..."></textarea><button class="small" data-send="'+esc(r.id)+'">إرسال</button></div>';
    html += '<div style="display:flex;gap:8px;margin-top:8px;">';
    html += '<button class="ghost small" data-close="'+esc(r.id)+'">'+(r.status==='closed'?'إعادة فتح':'إغلاق')+'</button>';
    html += '<button class="ghost small" data-notify="'+esc(r.deviceId)+'">إشعار خاص</button>';
    html += '</div>';
    html += '</div>';
  }
  html += '</div>';
  return html;
}
function sendChat(id){
  var ta = document.getElementById('replyText_'+id);
  var text = ta ? ta.value.trim() : '';
  if(!text) return;
  api('POST','/admin/api/report/'+encodeURIComponent(id)+'/reply',{text:text}).then(function(){ load(); }).catch(function(e){ alert('خطأ: '+e.message); });
}
function toggleClose(id){ api('POST','/admin/api/report/'+encodeURIComponent(id)+'/close',{}).then(function(){ load(); }).catch(function(e){ alert(e.message); }); }
function sendPrivateNotif(deviceId){
  var title = prompt('عنوان الإشعار:','إشعار');
  if(!title) return;
  var body = prompt('نص الإشعار:','') || '';
  api('POST','/admin/api/notify-device',{deviceId:deviceId,title:title,body:body}).then(function(){ alert('تم الإرسال'); }).catch(function(e){ alert(e.message); });
}

function renderSettings(){
  var c = (st && st.computed) ? st.computed : {};
  var html = backBtn();
  html += '<div class="card"><b style="font-size:20px;">إحصائيات مباشرة</b><div class="stat" style="margin-top:14px;">';
  html += '<div class="box"><div class="num">'+esc(c.activeNow||0)+'</div><div class="lbl">مستخدم نشط الآن</div></div>';
  html += '<div class="box"><div class="num">'+esc(c.opensToday||0)+'</div><div class="lbl">فتحوا التطبيق اليوم</div></div>';
  html += '<div class="box"><div class="num">'+esc(c.newToday||0)+'</div><div class="lbl">مستخدم جديد اليوم</div></div>';
  html += '<div class="box"><div class="num">'+esc(c.newYest||0)+'</div><div class="lbl">مستخدم جديد أمس</div></div>';
  html += '<div class="box"><div class="num">'+esc(c.solvedToday||0)+'</div><div class="lbl">مرحلة محلولة اليوم</div></div>';
  html += '<div class="box"><div class="num">'+esc((st&&st.deviceCount)||0)+'</div><div class="lbl">إجمالي الأجهزة</div></div>';
  html += '<div class="box"><div class="num">'+esc((st&&st.stats&&st.stats.downloads)||0)+'</div><div class="lbl">تحميل APK</div></div>';
  html += '<div class="box"><div class="num">'+esc((st&&st.stats&&st.stats.siteVisits)||0)+'</div><div class="lbl">زيارات الموقع</div></div>';
  html += '<div class="box"><div class="num">'+esc((st&&st.stats&&st.stats.siteVisitsToday)||0)+'</div><div class="lbl">زيارات اليوم</div></div>';
  html += '<div class="box"><div class="num">'+esc((st&&st.reports)?st.reports.length:0)+'</div><div class="lbl">بلاغ</div></div>';
  html += '</div></div>';

  html += '<div class="card"><b style="font-size:20px;">تغيير كلمة المرور</b>';
  html += '<label>الحالية</label><input id="pwCur" type="password">';
  html += '<label>الجديدة</label><input id="pwNew" type="password">';
  html += '<button style="margin-top:14px;" onclick="changePw()">تغيير</button><div id="pwMsg"></div></div>';

  var key = (st && st.fcmServerKey) ? st.fcmServerKey : '';
  var masked = key ? ('••••'+key.slice(-6)) : 'غير مضبوط';
  html += '<div class="card"><b style="font-size:20px;">مفتاح FCM (Firebase)</b>';
  html += '<div class="muted" style="margin-top:8px;">الحالي: '+esc(masked)+'</div>';
  html += '<label>FCM Server Key</label><input id="fcmKey" type="password" placeholder="BFVw...">';
  html += '<button style="margin-top:14px;" onclick="saveFcmKey()">حفظ</button><div id="fcmMsg"></div></div>';

  var qr = (st && st.qr) ? st.qr : {};
  var qp = Array.isArray(qr.proxies) ? qr.proxies : [];
  html += '<div class="card"><b style="font-size:20px;">بروكسي كوريو (مصر)</b>';
  html += '<div class="muted" style="margin-top:8px;">شغال حالياً: '+esc(qr.count||0)+' بروكسي'+(qr.lastGood ? ' • آخر واحد ناجح: '+esc(qr.lastGood) : '')+'</div>';
  html += '<div class="muted" style="margin-top:6px;">السيرفر بره مصر، ومنصة كوريو بترفض أي طلب من بره مصر. عشان الموقع يشتغل لازم خروج من مصر. سطر لكل بروكسي: http://host:port أو http://user:pass@host:port — أو ريليه من جهازك في مصر: relay+https://xxxx.trycloudflare.com (شغّل node relay/relay.js ثم npx cloudflared tunnel --url http://localhost:8787)</div>';
  html += '<label>قائمة البروكسي</label><textarea id="qrProx" rows="4" style="width:100%;box-sizing:border-box;background:#0f172a;color:#e2e8f0;border:1px solid #334155;border-radius:10px;padding:10px;font-family:monospace;direction:ltr;">'+esc(qp.join(String.fromCharCode(10)))+'</textarea>';
  html += '<div class="muted" style="margin-top:6px;font-size:12px;">أو اضغط "تحديث تلقائي" وهو يدور على بروكسي مصري مجاني ويجربهم — المجاني بطيء وممكن يقطع، لو عايز ثبات استخدم بروكسي مدفوع.</div>';
  html += '<button style="margin-top:14px;" onclick="saveQrProxies()">حفظ</button> <button style="margin-top:14px;" onclick="refreshQrProxies()">تحديث تلقائي (مجاني)</button><div id="qrMsg"></div></div>';
  return html;
}
function changePw(){
  var cur = document.getElementById('pwCur').value;
  var nw = document.getElementById('pwNew').value;
  var msg = document.getElementById('pwMsg');
  msg.className = 'msg hidden';
  api('POST','/admin/api/password',{current:cur,next:nw}).then(function(){
    msg.className='msg ok'; msg.textContent='تم تغيير كلمة المرور';
  }).catch(function(e){
    msg.className='msg err'; msg.textContent=(e.message==='wrong_password')?'كلمة المرور الحالية غير صحيحة':('خطأ: '+e.message);
  });
}
function saveFcmKey(){
  var k = document.getElementById('fcmKey').value.trim();
  var msg = document.getElementById('fcmMsg');
  msg.className = 'msg hidden';
  api('POST','/admin/api/fcm-key',{key:k}).then(function(){
    msg.className='msg ok'; msg.textContent='تم حفظ المفتاح ✅';
    load();
  }).catch(function(e){
    msg.className='msg err'; msg.textContent='خطأ: '+e.message;
  });
}

function refreshQrProxies(){
  var msg = document.getElementById('qrMsg');
  msg.className = 'msg ok'; msg.textContent = 'جاري البحث عن بروكسي مصري شغال... ممكن ياخد دقيقة';
  api('POST','/admin/api/qr-proxies/refresh',{}).then(function(r){
    msg.className = 'msg ok'; msg.textContent = (r.busy ? 'فيه بحث شغال بالفعل...' : ('تم: '+(r.working||0)+' بروكسي شغال من '+(r.tested||0)+' متاح'));
    load();
  }).catch(function(e){
    msg.className = 'msg err'; msg.textContent = 'خطأ: ' + e.message;
  });
}
function saveQrProxies(){
  var ta = document.getElementById('qrProx');
  var msg = document.getElementById('qrMsg');
  msg.className = 'msg hidden';
  api('POST','/admin/api/qr-proxies',{proxies: ta ? ta.value : ''}).then(function(r){
    msg.className = 'msg ok'; msg.textContent = 'تم الحفظ ('+(r.count||0)+' بروكسي) ✅';
    load();
  }).catch(function(e){
    msg.className = 'msg err'; msg.textContent = 'خطأ: ' + e.message;
  });
}

function bindEvents(){
  var els = document.querySelectorAll('[data-del]');
  for(var i=0;i<els.length;i++) els[i].onclick = function(){ delNotif(this.getAttribute('data-del')); };
  els = document.querySelectorAll('[data-close]');
  for(var i=0;i<els.length;i++) els[i].onclick = function(){ toggleClose(this.getAttribute('data-close')); };
  els = document.querySelectorAll('[data-send]');
  for(var i=0;i<els.length;i++) els[i].onclick = function(){ sendChat(this.getAttribute('data-send')); };
  els = document.querySelectorAll('[data-notify]');
  for(var i=0;i<els.length;i++) els[i].onclick = function(){ sendPrivateNotif(this.getAttribute('data-notify')); };
}

function initAdmin(){
  var lf = document.getElementById('loginForm');
  if (lf) lf.addEventListener('submit', doLogin);
  var lb = document.getElementById('logoutBtn');
  if (lb) lb.onclick = doLogout;
  if (adminPw) { load(); } else { showLogin(); }
  console.log('ADMIN SCRIPT LOADED OK');
}
if (document.readyState === 'loading') { document.addEventListener('DOMContentLoaded', initAdmin); } else { initAdmin(); }
</script>
</body>
</html>`;