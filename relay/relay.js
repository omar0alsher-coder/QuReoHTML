#!/usr/bin/env node
// ALSHER X — Egypt relay
// Runs on a machine inside Egypt. The web app's server sends QuReo API calls
// here, and this script makes them from the Egyptian internet connection.
//
// Usage:  node relay/relay.js
// Then expose it with:  npx cloudflared tunnel --url http://localhost:8787
// and put  relay+https://<tunnel-url>  in the admin panel (Qureo proxy).

const http = require('http');
const https = require('https');

const PORT = parseInt(process.env.RELAY_PORT || '8787', 10);
const HOST = process.env.RELAY_HOST || '127.0.0.1';
const ALLOWED_HOSTS = ['me-tp.qureo.education', 'me-portal.qureo.education'];
const MAX_BODY = 1024 * 1024;

function send(res, code, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Content-Length': Buffer.byteLength(body) });
  res.end(body);
}

function forward(opts) {
  return new Promise((resolve, reject) => {
    let target;
    try { target = new URL(opts.url); } catch (e) { return reject(new Error('bad_url')); }
    if (target.protocol !== 'https:' || ALLOWED_HOSTS.indexOf(target.hostname) < 0) return reject(new Error('host_not_allowed'));
    const method = String(opts.method || 'GET').toUpperCase();
    const headers = {};
    const inH = opts.headers || {};
    for (const k in inH) {
      if (inH[k] == null) continue;
      headers[k] = String(inH[k]);
    }
    const body = (method === 'GET' || method === 'HEAD') ? null : (opts.body == null ? null : Buffer.from(String(opts.body)));
    if (body) headers['Content-Length'] = body.length;
    const req = https.request({
      hostname: target.hostname,
      port: 443,
      path: target.pathname + target.search,
      method: method,
      headers: headers,
      timeout: 30000
    }, res => {
      const chunks = [];
      let size = 0;
      res.on('data', c => {
        size += c.length;
        if (size > 6 * 1024 * 1024) { req.destroy(new Error('too_large')); return; }
        chunks.push(c);
      });
      res.on('end', () => {
        resolve({
          status: res.statusCode || 0,
          headers: {
            'location': res.headers.location || '',
            'x-cache': res.headers['x-cache'] || '',
            'content-type': res.headers['content-type'] || ''
          },
          setCookie: res.headers['set-cookie'] || [],
          body: Buffer.concat(chunks).toString('utf8')
        });
      });
      res.on('error', reject);
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
    if (body) req.write(body);
    req.end();
  });
}

const server = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://localhost');
  if (req.method === 'GET') {
    if (u.pathname === '/' || u.pathname === '/ping') {
      return send(res, 200, { ok: true, relay: 'alsher-x', time: Date.now() });
    }
    return send(res, 404, { error: 'not_found' });
  }
  if (req.method !== 'POST') return send(res, 405, { error: 'method_not_allowed' });
  let raw = '';
  let tooBig = false;
  req.setEncoding('utf8');
  req.on('data', c => { raw += c; if (raw.length > MAX_BODY) { tooBig = true; req.destroy(); } });
  req.on('end', () => {
    if (tooBig) return send(res, 413, { error: 'body_too_large' });
    let opts;
    try { opts = JSON.parse(raw || '{}'); } catch (e) { return send(res, 400, { error: 'bad_json' }); }
    forward(opts)
      .then(out => {
        console.log(new Date().toISOString(), opts.method || 'GET', opts.url, '->', out.status);
        send(res, 200, out);
      })
      .catch(e => {
        console.log(new Date().toISOString(), opts.method || 'GET', opts.url, '-> ERR', e.message);
        send(res, 200, { error: String((e && e.message) || 'relay_error') });
      });
  });
});

server.listen(PORT, HOST, () => {
  console.log('ALSHER X relay is running on http://localhost:' + PORT);
  console.log('Keep this window open. Next, in a second window run:');
  console.log('  npx cloudflared tunnel --url http://localhost:' + PORT);
  console.log('Copy the https://....trycloudflare.com link, then paste in admin:');
  console.log('  relay+https://....trycloudflare.com');
});
