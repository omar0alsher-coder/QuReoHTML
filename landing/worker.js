const BACKEND = 'http://nl-ams06.altare.global:26318';

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname.startsWith('/api/')) {
      const target = BACKEND + url.pathname + url.search;
      const headers = new Headers(request.headers);
      headers.delete('host');
      headers.delete('connection');
      const init = {
        method: request.method,
        headers: headers,
        body: (request.method === 'GET' || request.method === 'HEAD') ? undefined : request.body,
        redirect: 'manual'
      };
      try {
        const resp = await fetch(target, init);
        const outHeaders = new Headers(resp.headers);
        outHeaders.delete('content-encoding');
        return new Response(resp.body, { status: resp.status, statusText: resp.statusText, headers: outHeaders });
      } catch (e) {
        return new Response(JSON.stringify({ error: 'proxy_error', message: String(e && e.message) }), {
          status: 502,
          headers: { 'Content-Type': 'application/json; charset=utf-8' }
        });
      }
    }
    const asset = await env.ASSETS.fetch(request);
    if (url.pathname.endsWith('.apk')) {
      const h = new Headers(asset.headers);
      h.set('Content-Type', 'application/vnd.android.package-archive');
      const name = url.pathname.substring(url.pathname.lastIndexOf('/') + 1);
      h.set('Content-Disposition', 'attachment; filename="' + name + '"');
      h.set('Cache-Control', 'public, max-age=300');
      return new Response(asset.body, { status: asset.status, headers: h });
    }
    return asset;
  }
};