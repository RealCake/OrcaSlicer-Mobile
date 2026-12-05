#!/bin/bash
set -u
NDK=/opt/android-ndk-r23b
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
API=21
SRC=/work/src
mkdir -p /work/logs
cd "$SRC" || exit 1

if [ ! -f Python-3.10.12.tgz ]; then
  python3 - <<'PY'
import urllib.request
urllib.request.urlretrieve("https://www.python.org/ftp/python/3.10.12/Python-3.10.12.tgz", "Python-3.10.12.tgz")
print("downloaded")
PY
fi

rm -rf Python-3.10.12
tar xf Python-3.10.12.tgz || exit 1
cd Python-3.10.12 || exit 1

mkdir -p /work/bin
ln -sf $TC/bin/llvm-readelf /work/bin/aarch64-linux-android-readelf
ln -sf $TC/bin/llvm-nm /work/bin/aarch64-linux-android-nm
ln -sf $TC/bin/llvm-objdump /work/bin/aarch64-linux-android-objdump
export PATH=/work/bin:$PATH
export CC=$TC/bin/aarch64-linux-android${API}-clang
export CXX=$TC/bin/aarch64-linux-android${API}-clang++
export AR=$TC/bin/llvm-ar
export RANLIB=$TC/bin/llvm-ranlib
export STRIP=$TC/bin/llvm-strip
export CFLAGS="-O2 -fPIE -fno-strict-aliasing"
export LDFLAGS="-pie"
export ac_cv_buggy_getaddrinfo=no
export ac_cv_file__dev_ptmx=yes
export ac_cv_file__dev_ptc=no
export ac_cv_lib_util_openpty=no
export ac_cv_header_util_h=no

./configure \
  --host=aarch64-linux-android --build=x86_64-pc-linux-gnu \
  --without-ensurepip --disable-shared \
  --disable-test-modules \
  --prefix=/work/out/python-android \
  --with-build-python=/usr/bin/python3.10 > /work/logs/py-configure.log 2>&1
echo "configure exit=$?"
tail -n 20 /work/logs/py-configure.log
# Optional continuation: make -k -j4, then package-cpython-android.sh
