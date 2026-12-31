#!/usr/bin/env bash
# Signs a built app bundle for Google Play with the upload key (android/upload.properties). Google signs the delivered app itself.
# Usage: bash tools/play.sh <app-release.aab> <out.aab>      (needs JAVA_HOME)
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"; bin="$(cygpath "${JAVA_HOME:-/usr}" 2>/dev/null || echo "${JAVA_HOME:-/usr}")/bin"
prop() { sed -n "s/^$1=//p" "$here/android/upload.properties" | tr -d '\r'; }
export UP="$(prop storePassword)"
cp "$1" "$2"
zip -q -d "$2" 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/MANIFEST.MF' >/dev/null 2>&1 || python - "$2" <<'PY'
import sys, zipfile, os
p = sys.argv[1]; t = p + '.tmp'
with zipfile.ZipFile(p) as a, zipfile.ZipFile(t, 'w', zipfile.ZIP_DEFLATED) as b:
    for i in a.infolist():
        if not (i.filename.startswith('META-INF/') and i.filename.rsplit('.', 1)[-1] in ('SF', 'RSA', 'MF')): b.writestr(i, a.read(i))
os.replace(t, p)
PY
"$bin/jarsigner" -keystore "$(cygpath -m "$here" 2>/dev/null || echo "$here")/android/$(prop storeFile)" -storetype PKCS12 -storepass:env UP -digestalg SHA-256 -sigalg SHA256withRSA "$2" "$(prop keyAlias)" > /dev/null
"$bin/jarsigner" -verify "$2" | grep verified
