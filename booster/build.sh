#!/data/data/com.termux/files/usr/bin/bash
# بناء تطبيق ALsher Booster على Termux
set -e
cd "$(dirname "$0")"
BT="$HOME/.android_build_tools/build-tools"
A_JAR="$HOME/.android_build_tools/android.jar"
if [ ! -x "$BT/d8" ] || [ ! -f "$A_JAR" ]; then
  echo "شغّل build.sh الأصلي مرة واحدة عشان أدوات أندرويد تتحمل"
  exit 1
fi
LIBS="libs/shizuku-api.jar:libs/shizuku-provider.jar:libs/shizuku-shared.jar:libs/shizuku-aidl.jar"
rm -rf obj bin && mkdir -p obj bin
javac -source 1.8 -target 1.8 -cp "$A_JAR:$LIBS" -d obj src/com/alsher/booster/*.java
(cd obj && jar cf ../bin/app-classes.jar .)
"$BT/d8" --min-api 24 --lib "$A_JAR" --output bin/ bin/app-classes.jar libs/shizuku-api.jar libs/shizuku-provider.jar libs/shizuku-shared.jar libs/shizuku-aidl.jar
rm -f bin/app-classes.jar
"$BT/aapt" package -f -M AndroidManifest.xml -S res -A assets -I "$A_JAR" -F bin/base.apk
(cd bin && "$BT/aapt" add base.apk classes.dex)
"$BT/zipalign" -f 4 bin/base.apk bin/aligned.apk
if [ ! -f ../debug.keystore ]; then
  keytool -genkeypair -keystore ../debug.keystore -storetype JKS -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks ../debug.keystore --ks-pass pass:android --key-pass pass:android --out bin/ALsherBooster.apk bin/aligned.apk
cp bin/ALsherBooster.apk ../releases/alsher-booster-1.10.apk
echo "تم: $(cd .. && pwd)/releases/alsher-booster-1.10.apk"
