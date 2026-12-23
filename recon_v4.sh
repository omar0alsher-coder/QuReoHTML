#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. متابعة تحويل /api (وين يروح؟) ==="
curl -s -I -L -A "Mozilla/5.0" "$SITE/api" | grep -iE 'location|HTTP/'

echo "=== 2. البحث عن ملفات إعدادات حساسة (Config Leaks) ==="
for file in ".env" ".git/config" "config.php" "phpinfo.php" "admin.php" "db.php"; do
    STATUS=$(curl -s -o /dev/null -w "%{http_code}" -A "Mozilla/5.0" "$SITE/$file")
    echo "المسار /$file -> $STATUS"
done

echo "=== 3. استخراج أي روابط (API) من الجافاسكربت ==="
curl -s -A "Mozilla/5.0" "$SITE/js/opinions.js" | grep -oE 'https?://[^"'\'' ]+' | sort -u
curl -s -A "Mozilla/5.0" "$SITE/js/global.js" | grep -oE 'https?://[^"'\'' ]+' | sort -u

echo "=== 4. فحص الموقع الثاني المذكور في sitemap ==="
curl -s -I -A "Mozilla/5.0" "https://ahmed-fadl.com/" | grep -iE 'server|x-powered-by|set-cookie'
