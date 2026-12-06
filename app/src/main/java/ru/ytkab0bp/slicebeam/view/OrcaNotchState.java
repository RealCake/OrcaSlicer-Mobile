package ru.ytkab0bp.slicebeam.view;

import ru.ytkab0bp.slicebeam.utils.Prefs;

/**
 * How many orcas the status bar holds, for this run of the app only.
 *
 * The pod starts empty, every successful slice adds one, and the count lives in memory: it is gone
 * as soon as the process is, so a fresh start always begins with an empty strip. (It deliberately
 * survives an activity restart, such as a rotation, because that is not a restart of the app.)
 */
public final class OrcaNotchState {
    private static final String LEGACY_COUNT = "orca_notch_count";
    private static final String LEGACY_SLICED = "orca_notch_sliced";

    /** Ceiling on the pod: keeps the strip readable and the frame budget flat. */
    public static final int MAX_ORCAS = 16;

    private static int count;
    private static boolean legacyCleared;

    private OrcaNotchState() {}

    /** How many orcas have been earned in this run, clamped to {@link #MAX_ORCAS}. */
    public static int count() {
        clearLegacyKeys();
        return count;
    }

    /** Called after a successful slice: adds one more orca. */
    public static void markSliced() {
        clearLegacyKeys();
        if (count < MAX_ORCAS) count++;
        // Slicing finishes on a worker thread; ValueAnimator may only be created on a Looper thread.
        ru.ytkab0bp.slicebeam.utils.ViewUtils.postOnMainThread(OrcaNotchView::onSliceCompleted);
    }

    /** Old builds persisted the pod; drop those keys so a stale count cannot resurface. */
    private static void clearLegacyKeys() {
        if (legacyCleared) return;
        legacyCleared = true;
        try {
            Prefs.getPrefs().edit().remove(LEGACY_COUNT).remove(LEGACY_SLICED).apply();
        } catch (Throwable ignored) {
        }
    }
}
