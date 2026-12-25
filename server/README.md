# ALSHER X server (Altare)

Single file, zero dependencies. Works on Node.js 18/20+.

## Upload to Altare (one time)

1. Open the ALSHER X server page on Altare (`console.altare.gg` → تطبيقات → ALSHER X).
2. Open the file manager (**الملفات** / Files) and upload `server/index.js` to the server root
   (`/home/container/index.js`). Or create a new file named `index.js` and paste the content.
3. Press **ابدأ** (Start). The console shows:

   ```
   ALSHER X server is running on port 26318
   Admin panel: /admin
   Admin password: xxxxxxxx
   ```

4. Open the control panel in the browser:
   `http://nl-ams06.altare.global:26318/admin`
   and sign in with the password from the console.

Server address (used by the app): `http://nl-ams06.altare.global:26318`

## What the panel does

- **التحديثات**: upload a new APK (versionCode + versionName + notes) → every user with an older
  version gets the in-app update dialog and a notification.
- **الإشعارات**: send a notification to all users (arrives in the app and as a system notification).
- **البلاغات**: read problem reports from users, reply to them (the user gets a notification and
  sees the reply in the app), close/open reports.
- **الإعدادات**: stats + change the panel password.

## Public URLs

- `GET /api/update?vc=2` — update check
- `GET /download/app.apk` — latest APK
- `POST /api/report`, `GET /api/reports?deviceId=...`, `POST /api/reports/ack`
- `GET /api/notifications?since=0&deviceId=...`
- `POST /api/device`
- `GET /privacy` — privacy policy (for the store)

Data is saved in `/home/container/data/` (`data.json` + `app.apk`).
