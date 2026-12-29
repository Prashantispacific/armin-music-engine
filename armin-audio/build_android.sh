#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
JNI_LIBS_DIR="${REPO_ROOT}/app/src/main/jniLibs"

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  NDK_BASE="${ANDROID_HOME:-/opt/android-sdk}/ndk"
  if [ -d "${NDK_BASE}" ]; then
    ANDROID_NDK_HOME="$(find "${NDK_BASE}" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
    export ANDROID_NDK_HOME
  fi
fi

if [ -z "${ANDROID_NDK_HOME:-}" ] || [ ! -d "${ANDROID_NDK_HOME}" ]; then
  echo "ERROR: ANDROID_NDK_HOME not found. Install NDK via Android SDK Manager." >&2
  exit 1
fi

echo "Using ANDROID_NDK_HOME=${ANDROID_NDK_HOME}"
cd "${SCRIPT_DIR}"

cargo ndk \
  -t arm64-v8a \
  -t armeabi-v7a \
  -P 26 \
  -o "${JNI_LIBS_DIR}" \
  build --release

ls -lh "${JNI_LIBS_DIR}/arm64-v8a/libarmin_audio.so" "${JNI_LIBS_DIR}/armeabi-v7a/libarmin_audio.so"
