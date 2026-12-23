#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. سحب صفحة الدخول ==="
curl -s -A "Mozilla/5.0" "$SITE/login.php" > login.html

echo "=== 2. استخراج الأكواد المدمجة (Inline Scripts) اللي تمسك الفورم ==="
# نبحث عن كلمة fetch أو ajax أو XMLHttpRequest داخل الصفحة، ونطبع السياق مالتها
grep -oE '.{0,100}(fetch|ajax|XMLHttpRequest|\.post\()\s*\(.{0,200}' login.html | head -20

echo -e "\n=== 3. البحث عن أي رابط ينتهي بـ .php داخل سكربت الصفحة ==="
grep -oE "['\"][^'\"]+\.php[^'\"]*['\"]" login.html | sort -u

echo -e "\n=== 4. البحث عن أسماء المتغيرات المتعلقة بالإرسال ==="
grep -oE '(action|url|endpoint)\s*[:=]\s*["'\''][^"'\'']+["'\'']' login.html | head -10
