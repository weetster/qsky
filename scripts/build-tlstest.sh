#!/usr/bin/env bash
# Builds the TLS test APK the same way locally and in CI:
#   gradle assembleRelease -> strip unsigned AGP metadata -> re-sign -> inspect.
# Output: dist/qsky-tlstest.apk
set -euo pipefail
cd "$(dirname "$0")/.."

export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
BT="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
APK=dist/qsky-tlstest.apk

./gradlew --no-daemon :tlstest:assembleRelease

mkdir -p dist
cp tlstest/build/outputs/apk/release/tlstest-release.apk dist/unsigned.apk

# AGP adds this file outside the v1 signature, and BB10 may reject it.
# Uses Python's zipfile, since `zip` isn't always installed. Entries keep
# their compression, so native libs stay stored for zipalign.
python3 -I - dist/unsigned.apk dist/stripped.apk <<'PYEOF'
import sys, zipfile
drop = 'META-INF/com/android/build/gradle/app-metadata.properties'
with zipfile.ZipFile(sys.argv[1]) as src, zipfile.ZipFile(sys.argv[2], 'w') as dst:
    for info in src.infolist():
        if info.filename != drop:
            dst.writestr(info, src.read(info))
PYEOF
mv dist/stripped.apk dist/unsigned.apk
"$BT/zipalign" -f -p 4 dist/unsigned.apk dist/aligned.apk
"$BT/apksigner" sign --ks tlstest/qsky-test.keystore --ks-pass pass:android \
  --ks-key-alias qskytest --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true \
  --v3-signing-enabled false --v4-signing-enabled false \
  --out "$APK" dist/aligned.apk
rm -f dist/unsigned.apk dist/aligned.apk dist/*.idsig

echo "== apksigner verify"
"$BT/apksigner" verify -v --min-sdk-version 17 "$APK"
echo "== aapt2 dump badging"
"$BT/aapt2" dump badging "$APK"
echo "== unzip -l"
unzip -l "$APK"
echo "Built $APK"
