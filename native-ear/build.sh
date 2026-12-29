#!/usr/bin/env bash
# Builds libnevisear.so for the phone (arm64-v8a) and the emulator (x86_64) into app/src/main/jniLibs/.
# Needs the Rust std of both targets (once): rustup target add aarch64-linux-android x86_64-linux-android
# Usage (Git Bash): bash native-ear/build.sh            both
#                   bash native-ear/build.sh arm64-v8a  one ABI
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
NDK="${ANDROID_NDK_HOME:-$HOME/AppData/Local/Android/Sdk/ndk/28.2.13676358}"
export PATH="$HOME/.cargo/bin:$PATH"
case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) host=windows-x86_64 ext=.cmd ar=llvm-ar.exe ;;
    Darwin) host=darwin-x86_64 ext= ar=llvm-ar ;;
    *) host=linux-x86_64 ext= ar=llvm-ar ;;
esac
bin="$NDK/toolchains/llvm/prebuilt/$host/bin"
[ -d "$bin" ] || { echo "NDK not found at $NDK" >&2; exit 1; }
win() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }

abis=("$@")
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a x86_64)
for abi in "${abis[@]}"; do
    case "$abi" in
        arm64-v8a) target=aarch64-linux-android ;;
        x86_64) target=x86_64-linux-android ;;
        *) echo "unknown ABI $abi" >&2; exit 1 ;;
    esac
    [ -d "$(rustc --print sysroot)/lib/rustlib/$target/lib" ] ||
        { echo "Rust std for $target is missing: rustup target add $target" >&2; exit 1; }
    var=$(echo "$target" | tr 'a-z-' 'A-Z_')
    export "CARGO_TARGET_${var}_LINKER=$(win "$bin/${target}29-clang$ext")"
    export "CARGO_TARGET_${var}_AR=$(win "$bin/$ar")"
    # 16 KB pages: required by new Android phones
    export "CARGO_TARGET_${var}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384"
    (cd "$here" && cargo build --release --offline --lib --target "$target")
    mkdir -p "$here/../app/src/main/jniLibs/$abi"
    cp "${CARGO_TARGET_DIR:-$here/target}/$target/release/libnevisear.so" "$here/../app/src/main/jniLibs/$abi/"
    ls -l "$here/../app/src/main/jniLibs/$abi/libnevisear.so"
done
