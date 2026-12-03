# Engine upgrade: libslic3r 2.4.0 → 2.5.3

Branch: `feature/engine-2.5.3`

This document records what was ported, how it was merged, and the exact work
that remains before an APK built from this branch can slice.

## Where the app was

`app/src/main/jni/libslic3r` was an OrcaSlicer **v2.4.0** tree (452 of 494 files
byte-identical to upstream `v2.4.0`) with 42 files locally patched by this fork
(~+320/−480 lines: Android ifdefs, removed desktop-only paths, skirt/brim
plumbing, out-of-bounds guards).

Upstream delta covered here (v2.4.0 → v2.5.3, tag commit `40c0512`):

| metric | value |
| --- | --- |
| files changed in `src/libslic3r` | 582 |
| lines added / removed | +100,600 / −15,449 |
| files added | 130 |

Everything in the 2.5.0 feature release (plugins, belt printers, color mixing,
texture displacement, IDEX/IQEX, toolhead collision volumes, Speed Dial, Precise
Seam, new infill) plus the 2.5.1–2.5.3 maintenance fixes lives in that delta.

## What this branch does

1. **Engine sources replaced with v2.5.3** (`app/src/main/jni/libslic3r`).
2. **Fork patches re-applied by 3-way merge**, not by blind copy:
   ancestor = upstream v2.4.0, ours = upstream v2.5.3, theirs = this fork.
   - 25 files merged cleanly.
   - 17 files (36 hunks) conflicted; each was reviewed. Most fork edits were
     older upstream code that v2.5.3 has since superseded (skirt/brim grouping,
     time-estimation parsing, preset loading, tool ordering guards), so the
     upstream side was kept. The merged call sites already expect the v2.5.3
     signatures (e.g. `make_brim(..., &m_objectBrimAreasByInstance)`), which is
     why keeping upstream is the consistent choice.
   - `Brim.hpp` was taken wholesale from upstream for the same reason.
   - Fork-only files restored: `Shiny/Shiny.h`, `slic3r/Utils/ColorSpaceConvert.hpp`.
3. **CMake source list regenerated** from upstream's `lisbslic3r_sources`:
   451 → 549 entries, all present on disk.
4. **Clipper2 vendored** to `app/src/main/jni/clipper2` (15 files, from
   `deps_src/clipper2/Clipper2Lib`) and built as a static `clipper2` target.
   2.5.x replaced Clipper 1 usage with Clipper2 in `ClipperUtils`/`ClipperZUtils`.
5. **Dependency shims** in `app/src/main/jni/slicebeam/android_dep_shims.cpp`:
   - Draco (`.drc`) — only `Format/DRC.cpp` needs `draco/*`, which is not built
     for Android; the shim returns `false`.
   - Assimp — only `Format/AssimpImport.cpp` needs `assimp/*`; the shim returns
     `false`.
   Both features report a clean load failure instead of failing to link.
6. **CAD/Design tab excluded.** v2.5.3 gates `CAD/*` and the SolveSpace (SLVS)
   dependency behind `SLIC3R_CAD`, which stays OFF. No SLVS prebuilt is needed.

## What is still missing before it builds

The native build cannot run yet: `scripts/check-native-prebuilts.py arm64-v8a`
reports **61 missing imported artifacts** (13 Boost static libs, `libtbb`,
`libtbbmalloc`, 46 OCCT shared libraries). None of them are in git, and the
author's published APK cannot supply them (they are statically linked in).

Additionally, v2.5.3 raises the dependency floor:

| dependency | v2.4.0 | v2.5.3 | state here |
| --- | --- | --- | --- |
| OCCT | `TKXDESTEP`, `TKSTEP*` | `TKDESTEP`, `TKDE`, ... | must be rebuilt |
| Clipper2 | not used | required | vendored ✅ |
| CGAL | any 5.x/6.x | `find_package(CGAL 6.2)` | vendored copy is older |
| Assimp | not used | required | shimmed ✅ (feature off) |
| Draco | required | required | shimmed ✅ (feature off) |
| SLVS | not used | only with `SLIC3R_CAD` | not needed ✅ |
| oneTBB / Boost | 1.85 | unchanged | still missing |

Vendored third-party trees also drifted; measured against `deps_src` at v2.5.3:

| library | files changed | added | removed |
| --- | --- | --- | --- |
| libigl | 829 / 1244 | 291 | 134 |
| mcut | 22 / 29 | 1 | 203 (trimmed copy) |
| libnest2d | 12 / 28 | 2 | 0 |
| admesh | 7 / 8 | 1 | 0 |
| ankerl | 2 / 3 | 1 | 0 |
| nanosvg | 2 / 4 | 2 | 0 |
| semver | 1 / 3 | 1 | 0 |
| miniz, nlohmann, qoi, fast_float | 0–2 | 1–41 | 0 |

`libnest2d` and `mcut` matter most: arrangement and mesh boolean live there and
their APIs moved in 2.5.x.

## To finish

1. Build the Android dependency set for `arm64-v8a` (API 21) with NDK
   `23.1.7779620`: Boost 1.85 static, oneTBB static (`libtbb.a`,
   `libtbbmalloc.a`), and OCCT with the 2.5.3 toolkit names (`TKDE`, `TKDESTEP`,
   `TKVCAF`, `TKService`, ...). `scripts/build_all_deps_android.sh` is the
   starting point; it is written for Linux and hard-codes `$HOME` paths.
2. Drop them into `app/src/main/jniImports/{boost,oneTBB}` and
   `app/src/main/occt/jniLibs/arm64-v8a`, then
   `python scripts/check-native-prebuilts.py arm64-v8a` must pass.
3. Sync `libnest2d`, `mcut`, `admesh` and `libigl` from `deps_src` at v2.5.3
   (keep the trimmed file sets the app relies on).
4. Bump the vendored CGAL to ≥ 6.2, or relax the `find_package(CGAL 6.2)` call
   after checking which 6.2 APIs the new sources use.
5. Configure and build:
   `./gradlew :app:assembleDebug` (native path) and fix the remaining
   `beam_native.cpp` API drift — the shell was written against 2.4.0 and is
   expected to need updates for renamed `PrintConfig` options, `Print` accessors
   and multi-nozzle result plumbing.
6. Update `app/build.gradle`: `versionName` → `2.5.3`-based, `versionCode` bump,
   and `libslic3r_version.h` so the engine reports the new version.

## Verification performed in this session

- `./gradlew :app:assembleDebug -PusePrebuiltNative=true` — **BUILD SUCCESSFUL**
  (3m12s), produces `app/build/outputs/apk/debug/OrcaSlicerMobile_d996a9cadb.apk`
  (21.8 MB). This compiles Java, resources and packaging on the modified branch;
  it does not compile the native engine.
- CMake configure of `app/CMakeLists.txt` with NDK `23.1.7779620` (arm64-v8a,
  API 21, Ninja) — **exit 0, "Configuring done"**, so the 549-entry source list,
  the new `clipper2` target, include dirs and link libraries are valid and every
  listed source exists.
- Clipper2 compiled with NDK clang 12 for `--target=aarch64-linux-android21`
  (plus oneTBB headers): **5/5 files compile clean** — `clipper.engine.cpp`,
  `clipper.offset.cpp`, `clipper.rectclip.cpp`, `clipper.triangulation.cpp`,
  `clipper2_z.cpp`.
- `python scripts/check-native-prebuilts.py arm64-v8a` — 3 present / 61 missing
  (the engine build stops at the first missing header: oneTBB, then Boost, then
  OCCT).
- Submodules `EventBus` and `SAPIL` had to be initialised
  (`git submodule update --init`) before Gradle would configure at all.
- No UI/UX or slice-output testing was attempted; G-code equivalence must be
  validated by slicing real projects once the native build is possible.

---

## Final state (native build green)

The engine now **compiles and links** and the debug APK is produced with the
2.5.3 engine inside it:

| item | value |
| --- | --- |
| APK | pp/build/outputs/apk/debug/OrcaSlicerMobile_66d3f6cdde.apk, 63.8 MB |
| engine | libslic3r.so, 47 MB, plus 48 OCCT toolkits |
| Gradle | BUILD SUCCESSFUL, 78 tasks |

### Dependency matrix as resolved

Built in a Linux container (Ubuntu 22.04, NDK 23.1.7779620, host networking)
with scripts/build-deps-android.sh, then installed by install_deps.py:

| dependency | version | notes |
| --- | --- | --- |
| oneTBB | 2021.5.0 | static libtbb.a, libtbbmalloc.a; NDK's -Werror=format-security had to be relaxed to -Wformat-security because oneTBB strips -Werror and leaves an invalid =format-security |
| Boost | 1.85 | built with 2 (	oolset=clang-android), renamed to the -clang-mt-a64-1_85 names the app imports; Boost-for-Android's ICU linkage does not work with this NDK |
| OCCT | 8.0.1 | FoundationClasses, ModelingData, ModelingAlgorithms, DataExchange, no visualization; toolkit list updated to TKDESTEP TKDE TKXCAF TKXSBase TKVCAF … |
| CGAL | 6.2 | replaced the vendored 5.4 tree |
| Eigen | 5.0.1 | replaced 3.3.7 (igl::placeholders.h needs Eigen::all) |
| Clipper2 | bundled 2.0.1 | new static target |
| OpenCV | 4.10.0 | core + imgproc + imgcodecs for TextureToColor/TexturePainting, plus its codec archives |
| libnoise | SoftFever 1.0 | new static target; the old 2.4 
oise.h conflicted and was removed |
| Shiny | deps_src | new static target |
| libpng | 1.6.43 | upgraded from 1.6.35 because OpenCV's decoder calls png_get_eXIf_1; pnglibconf.h had to be regenerated too |
| Draco / Assimp | — | still shimmed off (importers report failure) |

### Merge damage repaired while compiling

Beyond the 17 reviewed merge conflicts, several regions had merged into invalid
hybrids and were restored from upstream v2.5.3:

- GCode.cpp — orphaned brim lambda tail; obsolete plain-skirt call (upstream
  replaced it with skirt groups)
- Print.cpp — _make_skirt() hybrid, later the whole file
- FillBase.cpp, MeshBoolean.cpp — whole files (multiline join / CGAL blocks)
- GCode/SeamPlacer.cpp, SLA/IndexedMesh.cpp, AABBMesh.cpp,
  AABBTreeIndirect.hpp — igl::Hit became igl::Hit<float>
- GCode/ToolOrdering.cpp — guard referenced a variable that no longer exists
- Arrange.cpp — duplicate LARGE_COST_TO_REJECT (now a libnest2d macro)
- CGAL/gdb_autoload.h — added .byte 0 so the .debug_gdb_scripts section is
  null terminated (lld rejects it otherwise)
- bl/Orient.cpp dropped from the build (orientation now lives in libslic3r)
- -imsvc → -isystem, OpenCV archives put in a --start-group with
  libpng/zlib/jpeg-static for static link order

### Not done

- UI/UX and G-code equivalence testing (left to the user, as requested).
- Draco and Assimp importers remain stubbed off.
- The prebuilt binaries (jniImports/boost, jniImports/oneTBB,
  occt/jniLibs, occt/include) stay out of git, matching the existing
  .gitignore; rebuild them with scripts/build-deps-android.sh +
  install_deps.py.