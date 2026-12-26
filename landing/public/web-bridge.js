/* Web bridge: gives the web page the same AndroidBridge API the Android app uses.
   Qureo requests go through the server CORS proxy (/api/qr), which sends them
   through an Egyptian proxy so the platform accepts them. */
(function () {
  if (window.AndroidBridge) return;
  var JAR_KEY = 'qr_cookie_jar_v1';
  var DEV_KEY = 'qr_web_device_id_v1';
  var NOTIF_KEY = 'alsher_last_notif_id';
  var jar = {};
  try { jar = JSON.parse(localStorage.getItem(JAR_KEY) || '{}') || {}; } catch (e) { jar = {}; }

  function saveJar() { try { localStorage.setItem(JAR_KEY, JSON.stringify(jar)); } catch (e) {} }

  function b64UrlToUtf8(s) {
    s = String(s || '').replace(/-/g, '+').replace(/_/g, '/');
    while (s.length % 4) s += '=';
    try {
      var bin = atob(s);
      var pct = '';
      for (var i = 0; i < bin.length; i++) pct += '%' + ('00' + bin.charCodeAt(i).toString(16)).slice(-2);
      return decodeURIComponent(pct);
    } catch (e) { return ''; }
  }
  function jwtPayload() {
    try {
      var tok = jar['egy_student_id_token'];
      if (!tok) return null;
      var parts = String(tok).split('.');
      if (parts.length < 2) return null;
      var txt = b64UrlToUtf8(parts[1]);
      return txt ? JSON.parse(txt) : null;
    } catch (e) { return null; }
  }

  function syncRequest(method, url, body) {
    var xhr = new XMLHttpRequest();
    xhr.open(method, url, false);
    if (body) xhr.setRequestHeader('Content-Type', 'application/json');
    try {
      xhr.send(body || null);
    } catch (e) {
      return { status: 0, body: JSON.stringify({ error: String((e && e.message) || e) }), debug: '', countryBlock: false };
    }
    return { status: xhr.status, body: xhr.responseText || '', debug: '', countryBlock: false };
  }

  function qrRequest(method, url, body) {
    var xhr = new XMLHttpRequest();
    xhr.open('POST', '/api/qr', false);
    xhr.setRequestHeader('Content-Type', 'application/json');
    try {
      xhr.send(JSON.stringify({ method: method, url: url, body: (body == null ? null : body), cookies: jar }));
    } catch (e) {
      return { status: 0, body: JSON.stringify({ error: 'network' }), debug: '', countryBlock: false };
    }
    var r = null;
    try { r = JSON.parse(xhr.responseText || '{}'); } catch (e) { r = null; }
    if (!r || typeof r !== 'object') {
      return { status: 0, body: JSON.stringify({ error: 'proxy_http_' + xhr.status }), debug: '', countryBlock: false };
    }
    if (r.cookies && typeof r.cookies === 'object') { jar = r.cookies; saveJar(); }
    return { status: r.status || 0, body: r.body || '', debug: r.debug || '', countryBlock: !!r.countryBlock };
  }

  var bridge = {
    request: function (method, url, body) {
      url = String(url == null ? '' : url);
      var m = String(method || 'GET').toUpperCase();
      var res;
      if (url.indexOf('http://') === 0 || url.indexOf('https://') === 0) res = qrRequest(m, url, body);
      else res = syncRequest(m, url, body);
      return JSON.stringify(res);
    },
    setCookie: function (name, value) {
      if (name) { jar[String(name)] = value == null ? '' : String(value); saveJar(); }
    },
    clearCookies: function () { jar = {}; saveJar(); },
    getLastCookies: function () {
      return Object.keys(jar).map(function (k) { return k + '=' + jar[k]; }).join('; ');
    },
    isVpnActive: function () { return false; },
    getServerUrl: function () { return ''; },
    getVersionCode: function () { return 7; },
    getVersionName: function () { return '1.6'; },
    getDeviceId: function () {
      var id = '';
      try { id = localStorage.getItem(DEV_KEY) || ''; } catch (e) {}
      if (!id) {
        id = 'web_' + Math.random().toString(36).slice(2, 11);
        try { localStorage.setItem(DEV_KEY, id); } catch (e) {}
      }
      return id;
    },
    isOnline: function () { return navigator.onLine !== false; },
    getLastNotifId: function () {
      var v = 0;
      try { v = Number(localStorage.getItem(NOTIF_KEY) || 0) || 0; } catch (e) {}
      return v;
    },
    setLastNotifId: function (id) {
      try { localStorage.setItem(NOTIF_KEY, String(Number(id) || 0)); } catch (e) {}
    },
    showSystemNotification: function (title, body) {
      try {
        if (window.Notification && Notification.permission === 'granted') new Notification(title || 'ALSHER X', { body: body || '' });
      } catch (e) {}
    },
    toast: function (msg) { try { console.log('[toast]', msg); } catch (e) {} },
    consumeLaunchAction: function () { return '{}'; },
    openTelegram: function (url) { try { window.open(url, '_blank'); } catch (e) {} },
    showAppOpenAd: function () {},
    showInterstitial: function () {},
    showRewarded: function () {
      setTimeout(function () { try { if (window.onRewardEarned) window.onRewardEarned(); } catch (e) {} }, 30);
    },
    downloadUpdate: function (url) {
      try { window.open(url, '_blank'); } catch (e) {}
      setTimeout(function () { try { if (window.onUpdateDone) window.onUpdateDone(''); } catch (e) {} }, 200);
    },
    installUpdate: function () { return 'installing'; },
    getAvailableCourses: function () {
      var out = [];
      try {
        var json = jwtPayload();
        if (!json) return '[]';
        var seen = {};
        var push = function (id) {
          id = String(id || '');
          if (id && !seen[id]) { seen[id] = 1; out.push(id); }
        };
        if (json.selected_course && json.selected_course.content_id) push(json.selected_course.content_id);
        if (json.available_courses && json.available_courses.length) {
          for (var i = 0; i < json.available_courses.length; i++) {
            var c = json.available_courses[i] || {};
            if (c.content_id && String(c.content_id).indexOf('trial') < 0) push(c.content_id);
          }
        }
        var perms = String(json.permissions || '');
        if (perms.indexOf('python_short') >= 0) push('python_short_ar');
        if (perms.indexOf('python') >= 0 && perms.indexOf('python_short') < 0) push('python_ar');
        if (perms.indexOf('javascript') >= 0) push('javascript_ar');
      } catch (e) {}
      return JSON.stringify(out);
    },
    getCurrentCourseId: function () {
      try {
        var json = jwtPayload();
        if (json) {
          if (json.selected_course && json.selected_course.content_id) return String(json.selected_course.content_id);
          var selected = jar['student_selected_content_id'];
          if (selected) return String(selected);
          var perms = String(json.permissions || '');
          if (perms.indexOf('python_short') >= 0) return 'python_short_ar';
          if (perms.indexOf('python') >= 0) return 'python_ar';
          if (perms.indexOf('javascript') >= 0) return 'javascript_ar';
          var avail = json.available_courses || [];
          for (var i = 0; i < avail.length; i++) {
            var c = avail[i] || {};
            if (c.content_id && String(c.content_id).indexOf('trial') < 0) return String(c.content_id);
          }
          if (avail.length) return String(avail[0].content_id || '');
        } else {
          var sel2 = jar['student_selected_content_id'];
          if (sel2) return String(sel2);
        }
      } catch (e) {}
      return '';
    }
  };
  window.AndroidBridge = bridge;

  window.addEventListener('offline', function () { try { if (window.onNetworkChanged) window.onNetworkChanged(false); } catch (e) {} });
  window.addEventListener('online', function () { try { if (window.onNetworkChanged) window.onNetworkChanged(true); } catch (e) {} });
  document.addEventListener('visibilitychange', function () {
    if (!document.hidden) { try { if (window.onAppResume) window.onAppResume(); } catch (e) {} }
  });
})();
