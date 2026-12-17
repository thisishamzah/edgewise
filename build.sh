#!/bin/bash
# Command-line build without Gradle. See "Building" in the README for what it needs.
set -e
. "$(dirname "$0")/env.sh"
[ -f signing.env ] && . ./signing.env
KEYSTORE=${KEYSTORE:-edgewise.keystore}
rm -rf build/gen build/cls build/std build/*.apk build/classes.dex && mkdir -p build/gen build/cls
[ -f "$ANDROID_JAR" ] || stubs/make.sh
aapt package -f -m -J build/gen -M app/src/main/AndroidManifest.xml -S app/src/main/res -I "$FRAMEWORK" -F build/base.apk \
  --min-sdk-version 31 --target-sdk-version 36 --version-code $VC --version-name $VN
python3 patch_manifest.py build/base.apk
JAVA_OPTS="-Xmx2g" "$KOTLIN/bin/kotlinc" -no-jdk -no-reflect -jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class -Xstring-concat=inline \
  -cp "$ANDROID_JAR" -d build/cls app/src/main/java build/gen
javac -nowarn -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -d build/cls $(find build/gen -name '*.java') 2>&1 | grep -v 'warning\|Picked' || true
mkdir build/std && (cd build/std && unzip -qo "$KOTLIN/lib/kotlin-stdlib.jar" && rm -rf META-INF)
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/cls build/std
# dx can't translate Java 8 lambdas, and Android crashes when it reaches one. Kotlin 2.x's library is full of them;
# 1.8's has a few in two classes this app never calls (vararg compareBy, then, nullsFirst/Last, asStream).
BAD=$(dexdump -d build/classes.dex | awk '/Class descriptor/{c=$4} /invoke-custom/{print c}' | grep -v 'ComparisonsKt__ComparisonsKt;\|streams/jdk8/StreamsKt;' || true)
if [ -n "$BAD" ]; then echo "ERROR: untranslated lambdas in: $BAD" >&2; exit 1; fi
(cd build && cp base.apk a.apk && zip -qj a.apk classes.dex && zipalign -f 4 a.apk b.apk)
if [ ! -f "$KEYSTORE" ] || [ -z "$KEYSTORE_PASS" ]; then echo "Built build/b.apk, unsigned. Set KEYSTORE and KEYSTORE_PASS to sign it."; exit 0; fi
export KEYSTORE_PASS
apksigner sign --ks "$KEYSTORE" --ks-pass env:KEYSTORE_PASS --key-pass env:KEYSTORE_PASS --out build/Edgewise-$VN.apk build/b.apk
ls -l build/Edgewise-$VN.apk
