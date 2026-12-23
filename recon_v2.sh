#!/bin/bash
SITE="https://mohamed-saad-elmomaiz.com"

echo "=== 1. سحب كود الموقع ==="
curl -s -A "Mozilla/5.0 (Windows NT 10.0; Win64; x64)" "$SITE" -o new_site.html
echo "حجم الملف: $(ls -lh new_site.html | awk '{print $5}')"
echo "أول 500 حرف من الملف:"
head -c 500 new_site.html
echo -e "\n"

echo "=== 2. البحث عن أي ملفات JS (بصيغة أوسع) ==="
grep -oE 'src="[^"]+\.js"' new_site.html
grep -oE 'href="[^"]+\.js"' new_site.html

echo "=== 3. البحث عن كلمة supabase في الـ HTML ==="
grep -i "supabase" new_site.html

echo "=== 4. البحث عن أي uuid (tenant id) ==="
grep -oE '[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}' new_site.html | sort -u
