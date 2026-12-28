#!/usr/bin/env bash
# Build the pinned Concord Android core and the matching upstream JNI bridge.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
UPSTREAM_REPO="https://github.com/FossilizedProgrammer/yalda-vpn.git"
UPSTREAM_COMMIT="52a6af7b30aa26ce9ed704dfe78a070c01fec9a5"
ANDROID_API="${ANDROID_API:-24}"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
BUILD_ROOT="${CONCORD_BUILD_ROOT:-${ROOT}/build/concord-upstream}"

[[ -n "$SDK" && -d "$SDK" ]] || { echo "ANDROID_HOME/ANDROID_SDK_ROOT is missing" >&2; exit 2; }
if [[ -z "$NDK" ]]; then
  NDK="$(find "$SDK/ndk" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1 || true)"
fi
[[ -n "$NDK" && -d "$NDK" ]] || { echo "Android NDK not found" >&2; exit 2; }
command -v git >/dev/null
command -v cargo >/dev/null
cargo ndk --version >/dev/null 2>&1 || cargo install cargo-ndk --locked

export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK"
export ANDROID_NDK_HOME="$NDK" ANDROID_NDK_ROOT="$NDK"
export CARGO_BUILD_JOBS="${CARGO_BUILD_JOBS:-2}"

rm -rf "$BUILD_ROOT"
mkdir -p "$(dirname "$BUILD_ROOT")"
git clone --filter=blob:none --no-checkout "$UPSTREAM_REPO" "$BUILD_ROOT"
git -C "$BUILD_ROOT" sparse-checkout init --cone
git -C "$BUILD_ROOT" sparse-checkout set core/concord native-jni
git -C "$BUILD_ROOT" fetch --depth 1 origin "$UPSTREAM_COMMIT"
git -C "$BUILD_ROOT" checkout --detach FETCH_HEAD
[[ "$(git -C "$BUILD_ROOT" rev-parse HEAD)" == "$UPSTREAM_COMMIT" ]] || {
  echo "Pinned upstream source revision mismatch" >&2; exit 3;
}

LICENSE_SOURCE="$BUILD_ROOT/core/concord/LICENSE"
[[ -s "$LICENSE_SOURCE" ]] || { echo "Concord GPL license missing" >&2; exit 3; }
mkdir -p "$ROOT/app/src/main/assets/licenses"
install -m 0644 "$LICENSE_SOURCE" "$ROOT/app/src/main/assets/licenses/CONCORD-GPL-3.0.txt"
cat > "$ROOT/app/src/main/assets/licenses/CONCORD-SOURCE.txt" <<NOTICE
Concord Android runtime and JNI bridge
Upstream repository: https://github.com/FossilizedProgrammer/yalda-vpn
Pinned source commit: $UPSTREAM_COMMIT
Source directories: core/concord/ and native-jni/
License: GPL-3.0-or-later (see CONCORD-GPL-3.0.txt)
NOTICE

rm -rf "$ROOT/native-libs" "$ROOT/app/src/main/jniLibs/armeabi-v7a" "$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$ROOT/app/src/main/jniLibs"

echo "==> Build Concord core for armeabi-v7a and arm64-v8a"
(
  cd "$BUILD_ROOT/core/concord"
  cargo ndk -t armv7-linux-androideabi -t aarch64-linux-android \
    --platform "$ANDROID_API" -o "$ROOT/native-libs" build --release -p concord-android
)

for entry in "armeabi-v7a:armv7-linux-androideabi:arm-linux-androideabi" "arm64-v8a:aarch64-linux-android:aarch64-linux-android"; do
  abi="${entry%%:*}"
  rest="${entry#*:}"
  triple="${rest%%:*}"
  ndk_lib_triple="${rest##*:}"
  [[ -s "$ROOT/native-libs/$abi/libconcord.so" ]] || {
    echo "Missing libconcord.so for $abi" >&2; exit 4;
  }
  # The linker uses this file through CONCORD_LIB_DIR, but cargo-ndk only copies
  # the JNI crate output. Explicitly package the matching core beside libcore_jni.so.
  #
  # Concord's libconcord.so is linked against the NDK's shared C++ runtime.
  # Android does not provide libc++_shared.so as a system library: it must be
  # packaged for every ABI that uses it, otherwise loading libcore_jni.so fails.
  CXX_RUNTIME_SOURCE="$(find "$NDK/toolchains/llvm/prebuilt" -type f \
    -path "*/sysroot/usr/lib/$ndk_lib_triple/libc++_shared.so" -print -quit)"
  [[ -n "$CXX_RUNTIME_SOURCE" && -s "$CXX_RUNTIME_SOURCE" ]] || {
    echo "Missing NDK libc++_shared.so for $abi ($triple)" >&2; exit 5;
  }

  mkdir -p "$ROOT/app/src/main/jniLibs/$abi"
  install -m 0644 "$ROOT/native-libs/$abi/libconcord.so" "$ROOT/app/src/main/jniLibs/$abi/libconcord.so"
  install -m 0644 "$CXX_RUNTIME_SOURCE" "$ROOT/app/src/main/jniLibs/$abi/libc++_shared.so"
  echo "==> Build JNI bridge for $abi"
  (
    cd "$BUILD_ROOT/native-jni"
    CONCORD_LIB_DIR="$ROOT/native-libs/$abi" cargo ndk -t "$triple" \
      --platform "$ANDROID_API" -o "$ROOT/app/src/main/jniLibs" build --release
  )
done

for abi in armeabi-v7a arm64-v8a; do
  for lib in libconcord.so libcore_jni.so libc++_shared.so; do
    [[ -s "$ROOT/app/src/main/jniLibs/$abi/$lib" ]] || {
      echo "Missing $abi/$lib" >&2; exit 6;
    }
  done
done

echo "==> Native artifacts verified"
find "$ROOT/app/src/main/jniLibs" -type f -name '*.so' -printf '%P %s bytes\n' | sort
