#!/usr/bin/env bash
# Build the OrcaSlicer 2.5.3 Android (arm64-v8a, API 21) native dependency set.
#
# Versions are the ones OrcaSlicer 2.5.3 pins in deps/:
#   OCCT 8.0.1, Boost 1.85 (app naming), oneTBB 2021.5.0, CGAL 6.2
#
# Outputs land in /work/out/<component> and are copied into the app's
# jniImports / occt/jniLibs trees by the caller.
set -euo pipefail

NDK_VER=23.1.7779620
NDK_ZIP=android-ndk-r23b-linux.zip
NDK_URL=https://dl.google.com/android/repository/${NDK_ZIP}
NDK=/opt/android-ndk-r23b
ABI=arm64-v8a
API=21
JOBS=$(nproc)
WORK=/work
OUT=$WORK/out
LOG=$WORK/logs
mkdir -p "$OUT" "$LOG" "$WORK/src"

export ANDROID_NDK_ROOT=$NDK
TOOLCHAIN=$NDK/build/cmake/android.toolchain.cmake
CMAKE_ARGS=(
  -G Ninja
  -DCMAKE_TOOLCHAIN_FILE=$TOOLCHAIN
  -DANDROID_ABI=$ABI
  -DANDROID_PLATFORM=$API
  -DANDROID_STL=c++_shared
  -DCMAKE_BUILD_TYPE=Release
)

stage() { echo "$(date -Is) === $* ===" | tee -a "$LOG/all.log"; }
done_stage() { echo "$1" >> "$WORK/status"; }

# ---------------------------------------------------------------- toolchain
stage "apt packages"
if [ ! -f "$WORK/.apt-done" ]; then
  sed -i 's|http://archive.ubuntu.com|https://archive.ubuntu.com|g; s|http://security.ubuntu.com|https://security.ubuntu.com|g' /etc/apt/sources.list
  apt-get update -qq -o Acquire::Retries=5
  DEBIAN_FRONTEND=noninteractive apt-get install -y -qq -o Acquire::Retries=5 \
    build-essential cmake ninja-build git wget unzip python3 perl file \
    libtool autoconf pkg-config >/dev/null
  touch "$WORK/.apt-done"
fi
done_stage "apt"

stage "Android NDK $NDK_VER"
if [ ! -d "$NDK" ]; then
  wget -q -O /tmp/$NDK_ZIP "$NDK_URL"
  unzip -q /tmp/$NDK_ZIP -d /opt
  rm -f /tmp/$NDK_ZIP
fi
done_stage "ndk"

# ------------------------------------------------------------------- oneTBB
stage "oneTBB 2021.5.0"
if [ ! -f "$OUT/oneTBB/lib/libtbb.a" ]; then
  cd "$WORK/src"
  [ -d oneTBB ] || git clone -q --depth 1 --branch v2021.5.0 https://github.com/oneapi-src/oneTBB.git
  cmake -S oneTBB -B build-tbb "${CMAKE_ARGS[@]}" \
    -DTBB_TEST=OFF -DTBB_STRICT=OFF -DBUILD_SHARED_LIBS=OFF \
    -DCMAKE_INSTALL_PREFIX="$OUT/oneTBB" >>"$LOG/tbb.log" 2>&1
  cmake --build build-tbb -j "$JOBS" >>"$LOG/tbb.log" 2>&1
  cmake --install build-tbb >>"$LOG/tbb.log" 2>&1
fi
done_stage "tbb"

# -------------------------------------------------------------------- Boost
stage "Boost 1.85 (Boost-for-Android)"
if [ ! -d "$OUT/boost/lib/$ABI/lib" ]; then
  cd "$WORK/src"
  [ -d Boost-for-Android ] || git clone -q --recursive https://github.com/moritz-wundke/Boost-for-Android.git
  cd Boost-for-Android
  ./build-android.sh --boost=1.85.0 --arch=$ABI "$NDK" >>"$LOG/boost.log" 2>&1
  mkdir -p "$OUT/boost/lib/$ABI/lib" "$OUT/boost/include"
  find . -name 'libboost_*-clang-mt-a64-1_85.a' -exec cp {} "$OUT/boost/lib/$ABI/lib/" \;
  cp -r build/out/$ABI/boost/include/. "$OUT/boost/include/" 2>/dev/null || true
fi
done_stage "boost"

# --------------------------------------------------------------------- OCCT
stage "OCCT 8.0.1 (FoundationClasses, ModelingData, ModelingAlgorithms, DataExchange)"
if [ ! -f "$OUT/occt/lib/libTKDESTEP.so" ]; then
  cd "$WORK/src"
  if [ ! -d occt ]; then
    wget -q -O occt.tar.gz https://github.com/Open-Cascade-SAS/OCCT/archive/refs/tags/V8_0_1.tar.gz
    tar xzf occt.tar.gz && mv OCCT-8_0_1 occt && rm -f occt.tar.gz
  fi
  cmake -S occt -B build-occt "${CMAKE_ARGS[@]}" \
    -DBUILD_LIBRARY_TYPE=Shared \
    -DBUILD_MODULE_FoundationClasses=ON \
    -DBUILD_MODULE_ModelingData=ON \
    -DBUILD_MODULE_ModelingAlgorithms=ON \
    -DBUILD_MODULE_DataExchange=ON \
    -DBUILD_MODULE_Visualization=OFF \
    -DBUILD_MODULE_ApplicationFramework=OFF \
    -DBUILD_MODULE_Draw=OFF \
    -DBUILD_DOC_Overview=OFF \
    -DUSE_FREETYPE=OFF -DUSE_TK=OFF -DUSE_TCL=OFF \
    -DUSE_OPENGL=OFF -DUSE_GLES2=OFF -DUSE_DRACO=OFF -DUSE_RAPIDJSON=OFF \
    -DUSE_TK=OFF -D3RDPARTY_DIR=/work/3rdparty \
    -DCMAKE_INSTALL_PREFIX="$OUT/occt" >>"$LOG/occt.log" 2>&1
  cmake --build build-occt -j "$JOBS" >>"$LOG/occt.log" 2>&1
  cmake --install build-occt >>"$LOG/occt.log" 2>&1
fi
done_stage "occt"

# --------------------------------------------------------------------- CGAL
stage "CGAL 6.2 headers"
if [ ! -d "$OUT/cgal/include/CGAL" ]; then
  cd "$WORK/src"
  [ -d cgal ] || git clone -q --depth 1 --branch v6.2 https://github.com/CGAL/cgal.git
  mkdir -p "$OUT/cgal"
  cp -r cgal/include "$OUT/cgal/"
fi
done_stage "cgal"

stage "ALL DEPENDENCIES BUILT"
echo "BUILD_COMPLETE" >> "$WORK/status"
