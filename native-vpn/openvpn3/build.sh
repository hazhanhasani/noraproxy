#!/usr/bin/env bash
# Run from the repository root with the pinned checkouts alongside native-vpn.
set -euo pipefail
abi=${1:?Android ABI}
case "$abi" in
  arm64-v8a)    target=android-arm64; triple=aarch64; machine=AArch64 ;;
  armeabi-v7a)  target=android-arm; triple=armv7a; machine=ARM ;;
  x86_64)       target=android-x86_64; triple=x86_64; machine=X86-64 ;;
  x86)          target=android-x86; triple=i686; machine=80386 ;;
  *) exit 2 ;;
esac
export ANDROID_NDK_ROOT="$ANDROID_HOME/ndk/27.2.12479018"
tools="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin"
export PATH="$tools:$PATH"
compiler="$tools/${triple}-linux-android24-clang++"
if [[ $abi == armeabi-v7a ]]; then compiler="$tools/armv7a-linux-androideabi24-clang++"; fi
test -x "$compiler"
test "$(git -C openvpn3-upstream rev-parse HEAD)" = 10c6a56cb17fd015a2d24953c3c42145bbcdea58
test "$(git -C openssl-android-source rev-parse HEAD)" = 938b2b47eb2a7c2d12fd0f23aa14b560249883ca
out="$PWD/openvpn-output"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/include" "$out/libs/$abi"
cp -r /usr/include/asio /usr/include/asio.hpp "$work/include/"
tls="$work/tls"
mkdir "$tls"
git -C openssl-android-source archive HEAD | tar -xf - -C "$tls"
(
  cd "$tls"
  ./Configure "$target" -D__ANDROID_API__=24 no-shared no-tests no-apps -fPIC
  make -s -j3 build_libs
)
lib="$out/libs/$abi/libnoraopenvpn.so"
"$compiler" -std=c++17 -O2 -fPIC -shared -static-libstdc++ \
  -DASIO_STANDALONE -DUSE_ASIO -DUSE_OPENSSL -I"$work/include" -Iopenvpn3-upstream -I"$tls/include" \
  openvpn3-upstream/client/ovpncli.cpp native-vpn/openvpn3/nora.cpp \
  "$tls/libssl.a" "$tls/libcrypto.a" -pthread -ldl -llog -latomic \
  -Wl,--version-script=native-vpn/openvpn3/nora.exports -Wl,-z,defs,-z,max-page-size=16384 -o "$lib"
"$tools/llvm-strip" --strip-unneeded "$lib"
"$tools/llvm-readelf" -h "$lib" | grep -i "Machine:.*$machine"
"$tools/llvm-nm" -D --defined-only "$lib" > "$work/symbols"
for method in runNative stopNative statusNative; do
  grep -F "Java_com_v2ray_ang_ui_main_OpenCore_$method" "$work/symbols"
done
test "$(wc -l < "$work/symbols")" -eq 3
if [[ $abi == arm64-v8a ]]; then
  notices="$out/src/main/assets/licenses/openvpn3"
  mkdir -p "$notices"
  cp openvpn3-upstream/{COPYRIGHT.AGPLV3,LICENSE.rst} "$notices/"
  cp "$tls/LICENSE.txt" "$notices/OpenSSL.txt"
  cp /usr/share/doc/libasio-dev/copyright "$notices/ASIO.txt"
  cp native-vpn/openvpn3/SOURCES.txt "$notices/"
fi
