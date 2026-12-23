#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. استخراج كل الروابط من الصفحة الرئيسية ==="
curl -s -A "Mozilla/5.0" "$SITE" | grep -oE 'href="[^"]+"' | cut -d'"' -f2 | sort -u | grep -vE '^(http|#|mailto|tel|javascript)' | head -20

echo -e "\n=== 2. فحص مسارات لوحات التحكم الشائعة (PHP) ==="
PATHS=(
    "admin" "admin/" "admin/login.php" "admin/index.php" 
    "dashboard" "dashboard/" "cp" "controlpanel" 
    "login.php" "signin.php" "student/login.php" "teacher/login.php"
    "administrator" "manage" "panel"
)

for path in "${PATHS[@]}"; do
    STATUS=$(curl -s -o /dev/null -w "%{http_code}" -A "Mozilla/5.0" "$SITE/$path")
    if [ "$STATUS" != "404" ] && [ "$STATUS" != "403" ]; then
        echo "تم العثور على مسار: /$path -> رمز الرد: $STATUS"
    fi
done

echo -e "\n=== 3. فحص الموقع الثاني (ahmed-fadl.com) ==="
curl -s -A "Mozilla/5.0" "https://ahmed-fadl.com/" | grep -oE 'href="[^"]+"' | cut -d'"' -f2 | sort -u | grep -vE '^(http|#|mailto|tel|javascript)' | head -10
