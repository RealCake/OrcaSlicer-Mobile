package ru.ytkab0bp.slicebeam.slic3r;

import java.io.File;

public class GCodeProcessorResult {
    long pointer;

    public GCodeProcessorResult(File f) {
        pointer = Native.gcoderesult_load_file(f.getAbsolutePath(), f.getName());
    }

    /**
     * Reads a g-code file that is not the slicer's own output — for example the file a
     * post-processing script rewrote — while keeping the display/export name of the original slice.
     */
    public GCodeProcessorResult(File f, String name) {
        pointer = Native.gcoderesult_load_file(f.getAbsolutePath(),
                name == null || name.isEmpty() ? f.getName() : name);
    }

    GCodeProcessorResult(long ptr) {
        pointer = ptr;
    }

    public double getUsedFilamentMM(@GCodeViewer.ExtrusionRole int role) {
        return Native.gcoderesult_get_used_filament_mm(pointer, role);
    }

    public double getUsedFilamentG(@GCodeViewer.ExtrusionRole int role) {
        return Native.gcoderesult_get_used_filament_g(pointer, role);
    }

    public String getRecommendedName() {
        return Native.gcoderesult_get_recommended_name(pointer);
    }

    public void release() {
        if (pointer != 0) {
            Native.gcoderesult_release(pointer);
            pointer = 0;
        }
    }

    @Override
    protected void finalize() throws Throwable {
        release();
    }
}
