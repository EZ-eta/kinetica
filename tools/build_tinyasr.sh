#!/bin/sh
# Kinetica, a two-thumb gesture keyboard for Android.
# Copyright (C) 2026 Elia Zanella and the Kinetica contributors
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Builds libkinetica_asr.so, tinyasr (native/tinyasr, Rust) with its JNI bridge
# (native/jni), for each ABI Kinetica ships, into OUT/<abi>/. Called by the
# app's buildSpeechLibrary task.
#
# Needs cargo (rustup reads native/tinyasr/rust-toolchain.toml) and the Android
# NDK: ANDROID_NDK_HOME, else $ANDROID_HOME/ndk/$NDK_VERSION. Without either it
# says so and builds nothing, and the app ships without speech input, unless
# REQUIRED=1, when it fails instead.
#
# Usage: build_tinyasr.sh OUT [REQUIRED]
set -eu

OUT=$1
REQUIRED=${2:-0}
NDK_VERSION=27.2.12479018
API=26
ROOT=$(cd "$(dirname "$0")/.." && pwd)
TARGET_DIR="$ROOT/app/build/tinyasr"

skip() {
    if [ "$REQUIRED" = 1 ]; then
        echo "build_tinyasr: $1" >&2
        exit 1
    fi
    echo "build_tinyasr: $1; building without speech input" >&2
    rm -rf "$OUT"
    mkdir -p "$OUT"
    exit 0
}

command -v cargo >/dev/null 2>&1 || skip "no cargo"
NDK=${ANDROID_NDK_HOME:-}
if [ -z "$NDK" ] && [ -n "${ANDROID_HOME:-}" ]; then NDK="$ANDROID_HOME/ndk/$NDK_VERSION"; fi
[ -n "$NDK" ] && [ -d "$NDK" ] || skip "no Android NDK $NDK_VERSION"
BIN=$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)
[ -d "$BIN" ] || skip "no NDK toolchain under $NDK"

rm -rf "$OUT"
# Paths on the build machine never enter the library.
PATH_FLAGS="--remap-path-prefix=$ROOT=/kinetica --remap-path-prefix=${CARGO_HOME:-$HOME/.cargo}=/cargo"
export CARGO_INCREMENTAL=0

for pair in arm64-v8a:aarch64-linux-android:aarch64-linux-android \
            armeabi-v7a:armv7-linux-androideabi:armv7a-linux-androideabi \
            x86_64:x86_64-linux-android:x86_64-linux-android; do
    abi=${pair%%:*}
    rest=${pair#*:}
    rust_target=${rest%%:*}
    clang_target=${rest#*:}
    # tinyasr's 32-bit ARM kernels are NEON, which every armeabi-v7a Android device has and the
    # NDK assumes, but Rust's armv7 Android target leaves off by default.
    extra=""
    if [ "$abi" = armeabi-v7a ]; then extra="-C target-feature=+neon"; fi
    (cd "$ROOT/native/tinyasr" && RUSTFLAGS="$PATH_FLAGS $extra" cargo build --locked --release \
        --features c-api --target "$rust_target" --target-dir "$TARGET_DIR")
    mkdir -p "$OUT/$abi"
    "$BIN/$clang_target$API-clang" -shared -fPIC -O2 -Wall -Wextra -Werror \
        -ffile-prefix-map="$ROOT"=/kinetica \
        -I"$ROOT/native/tinyasr/include" \
        -o "$OUT/$abi/libkinetica_asr.so" \
        "$ROOT/native/jni/kinetica_asr.c" \
        "$TARGET_DIR/$rust_target/release/libtinyasr.a" \
        -Wl,--version-script="$ROOT/native/jni/exports.map" \
        -Wl,--gc-sections -Wl,--build-id=none -Wl,-z,max-page-size=16384 -s \
        -llog -lm
done
