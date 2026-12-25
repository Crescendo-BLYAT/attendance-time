#!/bin/sh
# Builds the server for the tablet app, one file per processor type. Gradle runs this.
# Usage: server/build-android.sh VERSION OUTPUT_FOLDER ABI...
# Needs Go and the Android NDK (ANDROID_NDK_HOME, or the newest one in ANDROID_HOME/ndk).
set -eu
cd "$(dirname "$0")"
version=$1 out=$2
shift 2
ndk=${ANDROID_NDK_HOME:-$(find "${ANDROID_HOME:?}/ndk" -mindepth 1 -maxdepth 1 | sort -V | tail -1)}
bin=$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin)
for abi; do
  case $abi in
    arm64-v8a) arch=arm64 cc=aarch64-linux-android29-clang ;;
    armeabi-v7a) arch=arm cc=armv7a-linux-androideabi29-clang ;;
    x86_64) arch=amd64 cc=x86_64-linux-android29-clang ;;
    *) echo "unknown processor type $abi" >&2; exit 1 ;;
  esac
  mkdir -p "$out/$abi"
  # Android only unpacks and runs files that are named like a library.
  CGO_ENABLED=1 GOOS=android GOARCH=$arch GOARM=7 CC="$bin/$cc" go build -trimpath -buildmode=pie \
    -ldflags "-s -w -X main.version=$version -extldflags=-Wl,-z,max-page-size=16384" -o "$out/$abi/libattendance.so" .
done
