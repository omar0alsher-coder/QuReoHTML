#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. استخراج كود الجافاسكربت اللي يرسل البيانات ==="
curl -s -A "Mozilla/5.0" "$SITE/login.php" -o login.html
# نطبع كود الـ fetch كامل عشان نشوف الهيدرز والبيانات المطلوبة
grep -A 15 "fetch('login_process.php'" login.html

echo -e "\n=== 2. فحص استجابة السيرفر بالتفصيل (Headers) ==="
# نرسل طلب فاضي ونشوف الهيدرز
curl -s -i -X POST "$SITE/login_process.php" -A "Mozilla/5.0" | head -20
