#!/data/data/com.termux/files/usr/bin/bash
# بناء تطبيق ALsher Hotspot (على Termux)
set -e
cd "$(dirname "$0")"
BT="$HOME/.android_build_tools/build-tools"
A_JAR="$HOME/.android_build_tools/android.jar"
if [ ! -x "$BT/d8" ] || [ ! -f "$A_JAR" ]; then
  echo "شغّل أولاً build.sh الأصلي مرة واحدة عشان أدوات أندرويد تتحمل"
  exit 1
fi
rm -rf obj bin && mkdir -p obj bin
javac -source 1.8 -target 1.8 -cp "$A_JAR" -d obj src/com/alsher/hotspot/MainActivity.java
"$BT/d8" --min-api 24 --output bin/ obj/com/alsher/hotspot/*.class --lib "$A_JAR"
"$BT/aapt" package -f -M AndroidManifest.xml -S res -I "$A_JAR" -F bin/base.apk
(cd bin && "$BT/aapt" add base.apk classes.dex)
"$BT/zipalign" -f 4 bin/base.apk bin/aligned.apk
if [ ! -f ../debug.keystore ]; then
  keytool -genkeypair -keystore ../debug.keystore -storetype JKS -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks ../debug.keystore --ks-pass pass:android --key-pass pass:android --out bin/ALsherHotspot.apk bin/aligned.apk
cp bin/ALsherHotspot.apk ../releases/alsher-hotspot-1.0.apk
echo "تم: $(cd .. && pwd)/releases/alsher-hotspot-1.0.apk"
