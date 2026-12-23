#!/bin/bash

echo "=== 1. فحص هيكل جدول المستخدمين (users) ==="
# نطبع السطور من CREATE TABLE users لين نهاية الجدول
sed -n '/CREATE TABLE users/,/);/p' db.sql

echo -e "\n=== 2. البحث عن أي بيانات (INSERT) في الملف كله ==="
grep -ic "INSERT INTO" db.sql
echo "عدد سطور الإدخال:"
grep -i "INSERT INTO" db.sql | head -10

echo -e "\n=== 3. البحث عن أي إيميل أو رقم موبايل داخل الملف ==="
grep -iE "@[a-zA-Z0-9.-]+|[0-9]{11}" db.sql | head -10

echo -e "\n=== 4. البحث عن كلمة admin أو password ==="
grep -iE "admin|password" db.sql | head -15
