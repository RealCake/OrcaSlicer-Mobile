package ru.ytkab0bp.slicebeam.view;

import ru.ytkab0bp.slicebeam.utils.Prefs;

/**
 * Whether the orcas in the status bar are allowed to move, and how many there are.
 *
 * The animation is a reward for slicing: until the user has sliced a model a single parked orca sits
 * by the camera hole, after that they swim. Every successful slice adds one more to the pod, and both
 * facts are remembered across launches.
 */
public final class OrcaNotchState {
    private static final String KEY_SLICED = "orca_notch_sliced";
    private static final String KEY_COUNT = "orca_notch_count";

    /** Ceiling on the pod: keeps the strip readable and the frame budget flat. */
    public static final int MAX_ORCAS = 16;

    private OrcaNotchState() {}

    public static boolean isSliced() {
        try {
            return Prefs.getPrefs().getBoolean(KEY_SLICED, false);
        } catch (Throwable t) {
            return false;
        }
    }

    /** How many orcas have been earned so far, clamped to {@link #MAX_ORCAS}. */
    public static int count() {
        try {
            int n = Prefs.getPrefs().getInt(KEY_COUNT, 0);
            if (n <= 0 && isSliced()) n = 1;      // migrated from the single-orca version
            return Math.max(0, Math.min(MAX_ORCAS, n));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Called after a successful slice: wakes the pod up and adds one more orca. */
    public static void markSliced() {
        try {
            int next = Math.min(MAX_ORCAS, count() + 1);
            Prefs.getPrefs().edit()
                    .putBoolean(KEY_SLICED, true)
                    .putInt(KEY_COUNT, next)
                    .apply();
        } catch (Throwable ignored) {
        }
        // Slicing finishes on a worker thread; ValueAnimator may only be created on a Looper thread.
        ru.ytkab0bp.slicebeam.utils.ViewUtils.postOnMainThread(OrcaNotchView::onSliceCompleted);
    }
}
