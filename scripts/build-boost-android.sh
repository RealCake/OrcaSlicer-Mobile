#!/usr/bin/env bash
# Build Boost 1.85 for Android arm64 with b2 and the NDK clang directly.
# Produces libboost_<name>-clang-mt-a64-1_85.a, the names app/CMakeLists.txt imports.
set -euo pipefail

NDK=/opt/android-ndk-r23b
CXX=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang++
WORK=/work
OUT=$WORK/out/boost
LOG=$WORK/logs
mkdir -p "$OUT/lib/arm64-v8a/lib" "$OUT/include" "$LOG"

cd "$WORK/src"
if [ ! -d boost_1_85_0 ]; then
  if [ -f Boost-for-Android/boost_1_85_0.tar.bz2 ]; then
    tar xjf Boost-for-Android/boost_1_85_0.tar.bz2
  else
    wget -q -O boost.tar.bz2 https://archives.boost.io/release/1.85.0/source/boost_1_85_0.tar.bz2
    tar xjf boost.tar.bz2
  fi
fi

cd boost_1_85_0
if [ ! -x ./b2 ]; then
  ./bootstrap.sh >"$LOG/boost-bootstrap.log" 2>&1
fi

cat > user-config.jam <<EOF
using clang : android
  : $CXX
  : <cxxflags>"--target=aarch64-none-linux-android21 -fPIC -stdlib=libc++ -O3 -DNDEBUG"
    <linkflags>"--target=aarch64-none-linux-android21 -stdlib=libc++"
  ;
EOF

./b2 -j"$(nproc)" \
  --user-config=./user-config.jam \
  toolset=clang-android target-os=android architecture=arm address-model=64 \
  threading=multi link=static runtime-link=static variant=release \
  --layout=system --build-dir=build-android stage >>"$LOG/boost-b2.log" 2>&1

# Rename to the -clang-mt-a64-1_85 suffix the app's CMake imports.
cd stage/lib
count=0
for f in libboost_*.a; do
  [ -e "$f" ] || continue
  base=${f%.a}
  case "$base" in
    *-clang-mt-a64-1_85) cp -f "$f" "$OUT/lib/arm64-v8a/lib/$f" ;;
    *) cp -f "$f" "$OUT/lib/arm64-v8a/lib/${base}-clang-mt-a64-1_85.a" ;;
  esac
  count=$((count + 1))
done
echo "boost libraries staged: $count"
cp -r ../../boost "$OUT/include/" 2>/dev/null || true
echo "BOOST_OK" >> "$WORK/status"
