package ru.ytkab0bp.slicebeam.utils;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * G-code post-processing support.
 *
 * The app ships no interpreter: PyPy has no official Android build (and the Termux builds are
 * linked against Termux's private prefix), so "PyPy (bundled)" runs a binary the user drops into
 * assets/pypy/bin/pypy or into the app's files/pypy directory. "Standalone" runs any executable
 * path the user picks (e.g. a static python pushed to /data/local/tmp). "Auto" prefers the bundled
 * PyPy, then python3 on PATH.
 *
 * Every run happens off the UI thread with a hard timeout, so a misbehaving script cannot stall
 * slicing.
 */
public final class PostProcessing {
    public static final int INTERP_AUTO = 0;
    public static final int INTERP_PYPY = 1;
    public static final int INTERP_STANDALONE = 2;

    private static final String K_ENABLED = "pp_enabled";
    private static final String K_INTERP = "pp_interp";
    private static final String K_INTERP_PATH = "pp_interp_path";
    private static final String K_SCRIPT = "pp_script";
    private static final String K_ARGS = "pp_args";

    private static final long TIMEOUT_MS = 180_000L;
    private static final int OUTPUT_LIMIT = 64 * 1024;

    private PostProcessing() {}

    private static SharedPreferences prefs() {
        return Prefs.getPrefs();
    }

    public static boolean isEnabled() {
        return prefs().getBoolean(K_ENABLED, false);
    }

    public static void setEnabled(boolean enabled) {
        prefs().edit().putBoolean(K_ENABLED, enabled).apply();
    }

    public static int getInterpreterMode() {
        return prefs().getInt(K_INTERP, INTERP_AUTO);
    }

    public static void setInterpreterMode(int mode) {
        prefs().edit().putInt(K_INTERP, mode).apply();
    }

    public static String getInterpreterPath() {
        return prefs().getString(K_INTERP_PATH, "");
    }

    public static void setInterpreterPath(String path) {
        prefs().edit().putString(K_INTERP_PATH, path == null ? "" : path).apply();
    }

    public static String getScriptPath() {
        return prefs().getString(K_SCRIPT, "");
    }

    public static void setScriptPath(String path) {
        prefs().edit().putString(K_SCRIPT, path == null ? "" : path).apply();
    }

    public static String getArguments() {
        return prefs().getString(K_ARGS, "");
    }

    public static void setArguments(String args) {
        prefs().edit().putString(K_ARGS, args == null ? "" : args).apply();
    }

    public static boolean isConfigured() {
        return isEnabled() && !getScriptPath().isEmpty();
    }

    public static String interpreterLabel(Context ctx, int mode) {
        switch (mode) {
            default:
            case INTERP_AUTO: return "Auto (bundled CPython, then PATH)";
            case INTERP_PYPY: return "Bundled Python (CPython 3.10, arm64)";
            case INTERP_STANDALONE: return "Standalone executable";
        }
    }

    /** Directory the bundled PyPy is extracted to (assets/pypy/bin/pypy is copied here once). */
    public static File bundledPypyDir(Context ctx) {
        return new File(ctx.getFilesDir(), "pypy");
    }

    /**
     * Resolves the interpreter to run, extracting the bundled PyPy on first use.
     *
     * @return absolute path, or null when nothing usable is configured.
     */
    public static String resolveInterpreter(Context ctx) {
        int mode = getInterpreterMode();
        if (mode == INTERP_STANDALONE) {
            String p = getInterpreterPath();
            return p.isEmpty() ? null : p;
        }
        String bundled = ensureBundledPypy(ctx);
        if (mode == INTERP_PYPY) return bundled != null ? bundled : findBundledNativePython(ctx);
        // AUTO: bundled PyPy, then a CPython packaged in jniLibs, then PATH.
        if (bundled != null) return bundled;
        String nativePy = findBundledNativePython(ctx);
        if (nativePy != null) return nativePy;
        return findOnPath("python3");
    }

    /**
     * Looks for a CPython built for Android (bionic) and packaged as a native library, e.g.
     * jniLibs/arm64-v8a/libcpython3.so.
     *
     * Android 10+ refuses to execute binaries stored in the app's writable data directory (W^X),
     * while files inside the APK's native library directory stay executable. That directory is the
     * only place a bundled interpreter can live, which is also why a plain Linux ARM64 build cannot
     * simply be copied onto the device.
     */
    public static String findBundledNativePython(Context ctx) {
        String dir = ctx.getApplicationInfo().nativeLibraryDir;
        if (dir == null) return null;
        File[] files = new File(dir).listFiles();
        if (files == null) return null;
        for (File f : files) {
            String n = f.getName();
            // Only the dedicated entry is considered: libpython3.x.so is the shared library, not an
            // executable, and running it would fail confusingly.
            if (n.startsWith("libcpython") && n.endsWith(".so") && f.canExecute()) return f.getAbsolutePath();
        }
        return null;
    }

    /** Extracts assets/python-stdlib.zip once; returns the PYTHONHOME directory. */
    public static File ensurePythonStdlib(Context ctx) {
        File home = new File(ctx.getFilesDir(), "python");
        File marker = new File(home, ".installed");
        if (marker.isFile()) return home;
        try {
            if (home.exists()) deleteRecursively(home);
            //noinspection ResultOfMethodCallIgnored
            home.mkdirs();
            try (java.util.zip.ZipInputStream in =
                         new java.util.zip.ZipInputStream(ctx.getAssets().open("python-stdlib.zip"))) {
                java.util.zip.ZipEntry e;
                byte[] buf = new byte[64 * 1024];
                while ((e = in.getNextEntry()) != null) {
                    File out = new File(home, e.getName());
                    if (e.isDirectory()) {
                        //noinspection ResultOfMethodCallIgnored
                        out.mkdirs();
                        continue;
                    }
                    File parent = out.getParentFile();
                    if (parent != null) {
                        //noinspection ResultOfMethodCallIgnored
                        parent.mkdirs();
                    }
                    try (java.io.OutputStream os = new java.io.FileOutputStream(out)) {
                        int n;
                        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    }
                }
            }
            //noinspection ResultOfMethodCallIgnored
            marker.createNewFile();
            return home;
        } catch (Exception e) {
            return null;
        }
    }

    private static void deleteRecursively(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursively(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static boolean isNativeLibraryInterpreter(Context ctx, String path) {
        String dir = ctx.getApplicationInfo().nativeLibraryDir;
        return dir != null && path != null && path.startsWith(dir);
    }

    /** Human-readable reason the current selection cannot run (null when it can). */
    public static String explainUnavailable(Context ctx) {
        if (!isEnabled()) return "Post-processing is disabled";
        if (getScriptPath().isEmpty()) return "No post-processing script selected";
        String interp = resolveInterpreter(ctx);
        if (interp != null) {
            File f = new File(interp);
            if (f.isAbsolute() && !f.canExecute())
                return "Interpreter is not executable: " + interp;
            return null;
        }
        if (getInterpreterMode() == INTERP_PYPY || getInterpreterMode() == INTERP_AUTO)
            return "No Python interpreter found. The bundled CPython 3.10 is shipped as "
                    + "jniLibs/arm64-v8a/libcpython3.so; if it is missing from this build, choose "
                    + "Standalone and point at an interpreter that already runs on this device and is "
                    + "executable by the app.";
        return "No standalone interpreter configured";
    }

    /** Extracts assets/pypy/bin/pypy once; returns its path when present and executable. */
    private static String ensureBundledPypy(Context ctx) {
        File dir = bundledPypyDir(ctx);
        File exe = new File(dir, "pypy");
        if (exe.isFile() && exe.canExecute()) return exe.getAbsolutePath();
        try {
            String[] list = ctx.getAssets().list("pypy");
            if (list == null || list.length == 0) return null;   // nothing bundled
            if (!dir.exists() && !dir.mkdirs()) return null;
            copyAsset(ctx, "pypy/pypy", exe);
            //noinspection ResultOfMethodCallIgnored
            exe.setExecutable(true, false);
            return exe.canExecute() ? exe.getAbsolutePath() : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static void copyAsset(Context ctx, String asset, File out) throws IOException {
        try (InputStream in = ctx.getAssets().open(asset);
             OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
    }

    private static String findOnPath(String name) {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String dir : path.split(File.pathSeparator)) {
            File f = new File(dir, name);
            if (f.isFile() && f.canExecute()) return f.getAbsolutePath();
        }
        return null;
    }

    public static final class Result {
        public final boolean ok;
        public final int exitCode;
        public final String output;
        public final String error;

        Result(boolean ok, int exitCode, String output, String error) {
            this.ok = ok;
            this.exitCode = exitCode;
            this.output = output;
            this.error = error;
        }
    }

    /**
     * Runs the configured script against {@code gcode}. Blocking; call from a worker thread.
     *
     * The g-code path is appended as the last argument, matching the desktop convention where the
     * slicer hands the exported file to the script.
     */
    public static Result run(Context ctx, File gcode) {
        String unavailable = explainUnavailable(ctx);
        if (unavailable != null) return new Result(false, -1, "", unavailable);

        String interp = resolveInterpreter(ctx);
        String script = getScriptPath();
        List<String> cmd = new ArrayList<>();
        cmd.add(interp);
        cmd.add(script);
        for (String a : splitArguments(getArguments())) cmd.add(a);
        cmd.add(gcode.getAbsolutePath());

        // Scripts such as "Brick Layers" do not edit the input: they write a sibling file
        // (<name>_brick.gcode) and leave the original untouched. Snapshot the directory so that
        // output can be detected and moved over the input afterwards.
        final java.io.File runDir = gcode.getParentFile();
        final long sizeBefore = gcode.length();
        final long mtimeBefore = gcode.lastModified();
        final java.util.Set<String> knownGcode = new java.util.HashSet<>();
        java.io.File[] before = runDir == null ? null : runDir.listFiles();
        if (before != null) {
            for (java.io.File f : before) {
                String n = f.getName().toLowerCase();
                if (n.endsWith(".gcode") || n.endsWith(".bgcode")) knownGcode.add(f.getName());
            }
        }

        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            pb.directory(gcode.getParentFile());
            if (isNativeLibraryInterpreter(ctx, interp)) {
                // Bundled aarch64 CPython: the interpreter needs its stdlib and, for the
                // extension modules in lib-dynload, the native library directory on the path.
                File home = ensurePythonStdlib(ctx);
                if (home == null)
                    return new Result(false, -1, "", "Could not unpack the bundled Python standard library");
                String libDir = ctx.getApplicationInfo().nativeLibraryDir;
                String prev = pb.environment().get("LD_LIBRARY_PATH");
                pb.environment().put("LD_LIBRARY_PATH",
                        prev == null || prev.isEmpty() ? libDir : libDir + ":" + prev);
                pb.environment().put("PYTHONHOME", home.getAbsolutePath());
                pb.environment().put("PYTHONPATH", home.getAbsolutePath() + "/lib/python3.10:"
                        + home.getAbsolutePath() + "/lib/python3.10/lib-dynload");
                pb.environment().put("PYTHONDONTWRITEBYTECODE", "1");
            }
            Process p = pb.start();
            StringBuilder out = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (out.length() < OUTPUT_LIMIT) out.append(line).append('\n');
                    }
                } catch (IOException ignored) {
                }
            });
            reader.setDaemon(true);
            reader.start();
            boolean finished = p.waitFor(TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            if (!finished) {
                p.destroyForcibly();
                return new Result(false, -1, out.toString(), "Post-processing timed out after " + (TIMEOUT_MS / 1000) + "s");
            }
            reader.join(2000);
            int code = p.exitValue();
            if (code != 0) {
                return new Result(false, code, out.toString(), "Script exited with code " + code);
            }

            boolean inputChanged = gcode.length() != sizeBefore || gcode.lastModified() != mtimeBefore;
            if (!inputChanged && runDir != null) {
                java.io.File produced = newestProducedGcode(runDir, knownGcode, gcode);
                if (produced != null) {
                    try {
                        java.nio.file.Files.copy(produced.toPath(), gcode.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        //noinspection ResultOfMethodCallIgnored
                        produced.delete();
                        out.append("\nApplied output from ").append(produced.getName());
                    } catch (IOException e) {
                        return new Result(false, code, out.toString(),
                                "Could not apply the script output: " + e);
                    }
                } else {
                    return new Result(false, code, out.toString(),
                            "The script finished but produced no g-code (checked for a *_brick style file).");
                }
            }
            return new Result(true, code, out.toString(), null);
        } catch (IOException e) {
            String msg = e.toString();
            if (msg.contains("EACCES") || msg.contains("Permission denied"))
                msg += "\n\nAndroid forbids executing binaries from the app's data directory "
                        + "(W^X policy since Android 10). A Linux ARM64 build will not run here either: "
                        + "Android uses bionic, not glibc. Ship a CPython built for Android as "
                        + "jniLibs/arm64-v8a/libcpython3.so, or use an embedded interpreter such as Chaquopy.";
            return new Result(false, -1, "", msg);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(false, -1, "", "Interrupted");
        }
    }

    /** Newest g-code file the script created next to the input (e.g. "x_brick.gcode"). */
    private static File newestProducedGcode(File dir, java.util.Set<String> known, File input) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        File newest = null;
        for (File f : files) {
            String n = f.getName().toLowerCase();
            if (!(n.endsWith(".gcode") || n.endsWith(".bgcode"))) continue;
            if (f.getName().equals(input.getName())) continue;
            if (known.contains(f.getName())) continue;
            if (newest == null || f.lastModified() > newest.lastModified()) newest = f;
        }
        return newest;
    }

    /**
     * Quick sanity check that a file still looks like sliced g-code.
     *
     * A user script that fails halfway can leave a truncated or rewritten file; re-parsing that
     * gave the viewer a result with no layers, which looked like all layer data had been lost.
     */
    public static boolean looksLikeToolpaths(File f) {
        if (f == null || !f.isFile() || f.length() < 4096) return false;
        int moves = 0;
        try (BufferedReader br = new BufferedReader(new java.io.FileReader(f))) {
            String line;
            int lines = 0;
            while ((line = br.readLine()) != null && lines++ < 400_000) {
                if (line.startsWith("G1 ") || line.startsWith("G0 ")) {
                    if (++moves >= 100) return true;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    /** Splits on whitespace while honouring single and double quotes. */
    public static List<String> splitArguments(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
                else cur.append(c);
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }
}
