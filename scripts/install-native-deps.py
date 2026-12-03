#!/usr/bin/env python3
"""Copy the built Android dependencies from the container output tree into the
paths app/CMakeLists.txt expects."""
import shutil
from pathlib import Path

REPO = Path(r"C:\Users\RC\AndroidStudioProjects\_orca\OrcaSlicer-Mobile")
JNI = REPO / "app" / "src" / "main" / "jni"
OUT = Path(r"C:\Users\RC\AndroidStudioProjects\_orca\deps\out")
ABI = "arm64-v8a"


def copy_tree(src: Path, dst: Path, pattern="*"):
    if not src.exists():
        print(f"  ! missing source {src}")
        return 0
    n = 0
    dst.mkdir(parents=True, exist_ok=True)
    for p in src.glob(pattern):
        if p.is_file():
            shutil.copy2(p, dst / p.name)
            n += 1
    print(f"  {n:3d} files -> {dst.relative_to(REPO)}")
    return n


print("oneTBB")
copy_tree(OUT / "oneTBB" / "lib", JNI / "jniImports" / "oneTBB" / "lib" / ABI, "*.a")
if (OUT / "oneTBB" / "include").exists():
    dst = JNI / "jniImports" / "oneTBB" / "include"
    if dst.exists():
        shutil.rmtree(dst)
    shutil.copytree(OUT / "oneTBB" / "include", dst)
    print(f"  include tree copied ({sum(1 for _ in dst.rglob('*'))} entries)")

print("Boost")
copy_tree(OUT / "boost" / "lib" / ABI / "lib", JNI / "jniImports" / "boost" / "lib" / ABI / "lib", "*.a")
if (OUT / "boost" / "include" / "boost").exists():
    dst = JNI / "jniImports" / "boost" / "include"
    dst.mkdir(parents=True, exist_ok=True)
    if not (dst / "boost").exists():
        shutil.copytree(OUT / "boost" / "include" / "boost", dst / "boost")
        print("  boost headers copied")

print("OCCT")
copy_tree(OUT / "occt" / "lib", REPO / "app" / "src" / "main" / "occt" / "jniLibs" / ABI, "*.so")
inc_src = OUT / "occt" / "include" / "opencascade"
if not inc_src.exists():
    inc_src = OUT / "occt" / "include"
if inc_src.exists():
    dst = REPO / "app" / "src" / "main" / "occt" / "include" / ABI
    if dst.exists():
        shutil.rmtree(dst)
    shutil.copytree(inc_src, dst)
    print(f"  headers copied -> {dst.relative_to(REPO)}")

print("CGAL")
cgal = OUT / "cgal" / "include" / "CGAL"
if cgal.exists():
    dst = JNI / "CGAL"
    if dst.exists():
        shutil.rmtree(dst)
    shutil.copytree(OUT / "cgal" / "include", JNI / "_cgal_include")
    # keep the app's layout: jni/CGAL holds the CGAL/ directory
    if (JNI / "_cgal_include" / "CGAL").exists():
        shutil.move(str(JNI / "_cgal_include" / "CGAL"), str(dst))
        shutil.rmtree(JNI / "_cgal_include", ignore_errors=True)
    print(f"  CGAL headers replaced ({sum(1 for _ in dst.rglob('*'))} entries)")

print("\nDone. Re-run: python scripts/check-native-prebuilts.py arm64-v8a")
