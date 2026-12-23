#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"
UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

# قائمة ملفات مهمة محتملة (نسخ احتياطية، إعدادات، لوحات تحكم، ملفات رفع)
FILES=(
  "admin.php" "admin/index.php" "admin/dashboard.php" "dashboard.php" "panel.php" "control.php"
  "config.php" "config.php.bak" "config.bak" ".env" ".env.bak" "env.php"
  "db.php" "db.php.bak" "database.php" "connection.php"
  "backup.sql" "backup.zip" "site.zip" "www.zip" "files.zip"
  "users.sql" "students.sql" "teacher.sql"
  "upload.php" "uploads.php" "file_manager.php" "elfinder.php"
  "install/" "setup/" "phpinfo.php" "test.php" "info.php"
  "logs.txt" "error.log" "debug.log" "access.log"
  "api/config.php" "api/users.php" "api/login.php" "api/v1/"
  "teacher/" "student/" "courses/admin.php"
  "sitemap.xml" "robots.txt" ".git/HEAD" ".git/config"
)

echo "=== جاري فحص الملفات المكشوفة ==="
for file in "${FILES[@]}"; do
  # نستخدم -L عشان نتبع التحويلات
  STATUS=$(curl -s -o /dev/null -w "%{http_code}" -L -A "$UA" "$SITE/$file")
  if [ "$STATUS" == "200" ]; then
    SIZE=$(curl -s -L -A "$UA" "$SITE/$file" | wc -c)
    echo "[!] ملف مفتوح: /$file -> الحجم: $SIZE بايت"
  fi
done
