package ru.ytkab0bp.slicebeam.view;

import ru.ytkab0bp.slicebeam.utils.Prefs;

/**
 * How many orcas the status bar should hold.
 *
 * The pod starts empty and every successful slice adds one, up to a ceiling; the count is remembered
 * across launches. There is deliberately no animal before the first slice.
 */
public final class OrcaNotchState {
    private static final String KEY_COUNT = "orca_notch_count";

    /** Ceiling on the pod: keeps the strip readable and the frame budget flat. */
    public static final int MAX_ORCAS = 16;

    private OrcaNotchState() {}

    /** How many orcas have been earned so far, clamped to {@link #MAX_ORCAS}. */
    public static int count() {
        try {
            int n = Prefs.getPrefs().getInt(KEY_COUNT, 0);
            return Math.max(0, Math.min(MAX_ORCAS, n));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Called after a successful slice: adds one more orca. */
    public static void markSliced() {
        try {
            int next = Math.min(MAX_ORCAS, count() + 1);
            Prefs.getPrefs().edit().putInt(KEY_COUNT, next).apply();
        } catch (Throwable ignored) {
        }
        // Slicing finishes on a worker thread; ValueAnimator may only be created on a Looper thread.
        ru.ytkab0bp.slicebeam.utils.ViewUtils.postOnMainThread(OrcaNotchView::onSliceCompleted);
    }
}
