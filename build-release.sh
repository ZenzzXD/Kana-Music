#!/usr/bin/env bash
# Build APK Kana "release" bertanda tangan dengan KEYSTORE TETAP.
# - Menaikkan versionCode otomatis setiap build (syarat update tanpa uninstall).
# - Menyalin hasil ke build-output/Kana.apk.
# Syarat update tanpa uninstall berikutnya: signature sama (keystore tetap) + versionCode lebih tinggi.
set -euo pipefail
cd "$(dirname "$0")"

GRADLE_FILE="app/build.gradle.kts"

# Naikkan versionCode +1 dan patch versionName (x.y.Z -> x.y.(Z+1)).
python3 - "$GRADLE_FILE" <<'PY'
import re, sys
p=sys.argv[1]
s=open(p).read()
m=re.search(r'versionCode\s*=\s*(\d+)', s)
old=int(m.group(1)); new=old+1
s=re.sub(r'versionCode\s*=\s*\d+', f'versionCode = {new}', s, count=1)
def bump_vn(mo):
    a,b,c=mo.group(1),mo.group(2),int(mo.group(3))
    return f'versionName = "{a}.{b}.{c+1}"'
s=re.sub(r'versionName\s*=\s*"(\d+)\.(\d+)\.(\d+)"', bump_vn, s, count=1)
open(p,'w').write(s)
print(f"versionCode -> {new}")
PY

export GRADLE_USER_HOME=/var/tmp/gradle-home
./gradlew assembleRelease --no-daemon

SRC="/var/tmp/kana-build/app/outputs/apk/release/app-universal-release.apk"
mkdir -p build-output
cp "$SRC" build-output/Kana.apk

echo "OK -> build-output/Kana.apk"
python3 -c "import re;s=open('$GRADLE_FILE').read();print('versionCode',re.search(r'versionCode = (\\d+)',s).group(1),re.search(r'versionName = \"([^\"]+)\"',s).group(1))"
