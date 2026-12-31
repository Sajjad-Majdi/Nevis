#!/usr/bin/env bash
# Packs a built release APK once more with the stronger Zopfli deflate (about 4 % smaller), aligns and signs it.
# Usage: bash tools/pack.sh <app-release.apk> <out.apk>      (needs JAVA_HOME and android/key.properties)
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
bt="${ANDROID_HOME:-$HOME/AppData/Local/Android/Sdk}"; bt="$(cygpath -m "$bt" 2>/dev/null || echo "$bt")/build-tools/37.0.0"
prop() { sed -n "s/^$1=//p" "$here/android/key.properties" | tr -d '\r'; }
export KS="$(prop storePassword)" KEY="$(prop keyPassword)"
rm -f "$2"
"$bt/zipalign" -z -p 4 "$1" "$2"
"$(cygpath "${JAVA_HOME:-/usr}" 2>/dev/null || echo "${JAVA_HOME:-/usr}")/bin/java" -jar "$bt/lib/apksigner.jar" sign --ks "$(cygpath -m "$here" 2>/dev/null || echo "$here")/android/$(prop storeFile)" \
    --ks-key-alias "$(prop keyAlias)" --ks-pass env:KS --key-pass env:KEY --min-sdk-version 29 --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false "$2"
ls -l "$2"
