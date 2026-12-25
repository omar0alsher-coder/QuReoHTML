#!/usr/bin/env bash
# Deploy server/index.js to Altare from your own machine (your IP passes Cloudflare).
# Usage:  ALTARE_TOKEN="your-token" bash deploy.sh
set -euo pipefail

API="https://console.altare.gg/api"
if [ -z "${ALTARE_TOKEN:-}" ]; then
  printf 'ALTARE_TOKEN: '; read -rs ALTARE_TOKEN; echo
fi
: "${ALTARE_TOKEN:?Set ALTARE_TOKEN first}"
SRC="${SRC:-https://raw.githubusercontent.com/omar0alsher-coder/QuReoHTML/ahmed-ultimate/server/index.js}"
WANT_SRV="${ALTARE_SERVER_ID:-a309ce35-218e-4909-8c07-130d862bdfe0}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

api() { # api METHOD PATH [extra curl args...]
  local m="$1" p="$2"; shift 2
  curl -sS -m 40 -X "$m" "$API$p" \
    -H "Authorization: Bearer $ALTARE_TOKEN" \
    -H "Accept: application/json" "$@"
}

echo "1) token info..."
api GET /api-tokens/self -o "$TMP/self.json"
TEAM="$(python3 - "$TMP/self.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
t = d.get('team') or {}
print(t.get('id') or d.get('teamId') or d.get('id') or '')
PY
)"
[ -n "$TEAM" ] || { echo "Cannot read team id:"; cat "$TMP/self.json"; exit 1; }
echo "   team=$TEAM"

echo "2) servers..."
api GET "/tenants/$TEAM/servers" -o "$TMP/servers.json"
SRV="$(python3 - "$TMP/servers.json" "$WANT_SRV" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
items = d.get('items') if isinstance(d, dict) else d
items = items or []
ids = [i.get('id') for i in items]
print('   found: ' + ', '.join(f"{i.get('id')} ({i.get('name')})" for i in items), file=sys.stderr)
print(sys.argv[2] if sys.argv[2] in ids else (ids[0] if ids else ''))
PY
)"
[ -n "$SRV" ] || { echo "No server found:"; cat "$TMP/servers.json"; exit 1; }
BASE="$API/tenants/$TEAM/servers/$SRV"
BASE_REL="/tenants/$TEAM/servers/$SRV"
echo "   server=$SRV"

echo "3) downloading server/index.js..."
curl -sS -m 40 -L "$SRC" -o "$TMP/index.js"
head -c 200 "$TMP/index.js" | grep -qi '<!doctype\|404: Not Found' && { echo "Download failed"; exit 1; }
python3 - "$TMP/index.js" "$TMP/write.json" <<'PY'
import json, sys
print(json.dumps({"path": "/index.js", "content": open(sys.argv[1], encoding="utf-8").read()}), file=open(sys.argv[2], "w"))
PY

echo "4) writing /index.js ..."
api POST "$BASE_REL/files/write" -H "Content-Type: application/json" --data-binary @"$TMP/write.json" -w "\n   HTTP %{http_code}\n"

echo "5) restarting server..."
api POST "$BASE_REL/power" -H "Content-Type: application/json" -d '{"signal":"restart"}' -w "\n   HTTP %{http_code}\n" || true
api POST "$BASE_REL/power" -H "Content-Type: application/json" -d '{"signal":"start"}' -w "\n   HTTP %{http_code}\n" || true

echo "6) waiting for data/data.json ..."
for i in $(seq 1 15); do
  sleep 2
  code="$(api GET "$BASE_REL/files/contents?path=/data/data.json" -o "$TMP/data.json" -w "%{http_code}" || true)"
  if [ "$code" = "200" ]; then
    python3 - "$TMP/data.json" <<'PY'
import json, sys, base64
d = json.load(open(sys.argv[1]))
c = d.get('content', d)
if isinstance(c, str):
    try: c = json.loads(c)
    except Exception:
        try: c = json.loads(base64.b64decode(c).decode())
        except Exception: c = {}
print("   ADMIN PASSWORD: " + str(c.get('adminPassword', '')))
app = c.get('app') or {}
print("   APK on server: " + str(app.get('versionName')) + " / code " + str(app.get('versionCode')))
PY
    exit 0
  fi
done
echo "data.json not ready yet. Open the console and check the log line: Admin password: ..."
