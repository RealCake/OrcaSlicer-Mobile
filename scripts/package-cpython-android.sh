#!/bin/bash
set -e
SRC=/work/src/Python-3.10.12
PKG=/work/out/python-android
rm -rf "$PKG"
mkdir -p "$PKG/prefix/lib/python3.10"

cp "$SRC/python.exe" "$PKG/libcpython3.so"

# Standard library, minus the parts a phone cannot use and the test suite.
cp -r "$SRC"/Lib/* "$PKG/prefix/lib/python3.10/"
cd "$PKG/prefix/lib/python3.10"
rm -rf test idlelib tkinter ensurepip lib2to3 distutils site-packages unittest/test turtledemo
mkdir -p lib-dynload
cp "$SRC"/build/lib.linux-aarch64-3.10/*.so lib-dynload/ 2>/dev/null || true

# Pre-compile with the matching 3.10 host interpreter so first import does not have to
# parse every module on the device (same magic number, so the .pyc files are valid).
python3.10 -m compileall -q -j4 . >/dev/null 2>&1 || true

cd "$PKG/prefix"
python3 - <<'PY'
import shutil, os
shutil.make_archive("/work/out/python-android/python-stdlib", "zip", ".")
print("zip bytes:", os.path.getsize("/work/out/python-android/python-stdlib.zip"))
PY

du -sh "$PKG/prefix" "$PKG/libcpython3.so"
