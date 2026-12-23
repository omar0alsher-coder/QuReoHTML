#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. فحص هيدرز السيرفر (شنو نوع الاستضافة) ==="
curl -s -I -A "Mozilla/5.0" "$SITE" | grep -iE 'server|x-powered-by|set-cookie'

echo "=== 2. فحص robots.txt و sitemap (يمكن يكشف لوحة التحكم) ==="
curl -s "$SITE/robots.txt"
echo ""
curl -s "$SITE/sitemap.xml" | head -c 200
echo -e "\n"

echo "=== 3. تنزيل وفحص ملفات الجافاسكربت ==="
for js in "js/global.js" "js/opinions.js"; do
    echo "--- فحص: $js ---"
    curl -s -A "Mozilla/5.0" "$SITE/$js" -o temp.js
    # البحث عن الروابط (API endpoints) والكلمات المفتاحية
    grep -oE '(fetch|axios|url|api|login|admin|php|json)[^;]{0,100}' temp.js | head -10
    echo -e "\n"
done

echo "=== 4. البحث عن مسارات مشهورة (Admin, API) ==="
for path in "admin" "login" "api" "dashboard" "control"; do
    STATUS=$(curl -s -o /dev/null -w "%{http_code}" -A "Mozilla/5.0" "$SITE/$path")
    echo "المسار /$path -> رمز الرد: $STATUS"
done

rm -f temp.js
