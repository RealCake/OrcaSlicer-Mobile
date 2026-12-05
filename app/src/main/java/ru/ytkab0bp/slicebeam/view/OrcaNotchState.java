package ru.ytkab0bp.slicebeam.view;

import ru.ytkab0bp.slicebeam.utils.Prefs;

/**
 * Whether the orca in the status bar is allowed to move.
 *
 * The animation is a reward for slicing: until the user has sliced a model the animal stays still,
 * after that the state is remembered across launches.
 */
public final class OrcaNotchState {
    private static final String KEY = "orca_notch_sliced";

    private OrcaNotchState() {}

    public static boolean isSliced() {
        try {
            return Prefs.getPrefs().getBoolean(KEY, false);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Called after a successful slice: wakes the orca up. */
    public static void markSliced() {
        try {
            Prefs.getPrefs().edit().putBoolean(KEY, true).apply();
        } catch (Throwable ignored) {
        }
        // Slicing finishes on a worker thread; ValueAnimator may only be created on a Looper thread.
        ru.ytkab0bp.slicebeam.utils.ViewUtils.postOnMainThread(OrcaNotchView::onSliceCompleted);
    }
}
