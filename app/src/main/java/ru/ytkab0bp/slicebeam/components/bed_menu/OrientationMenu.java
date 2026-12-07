package ru.ytkab0bp.slicebeam.components.bed_menu;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.snackbar.Snackbar;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import ru.ytkab0bp.eventbus.EventHandler;
import ru.ytkab0bp.slicebeam.R;
import ru.ytkab0bp.slicebeam.SliceBeam;
import ru.ytkab0bp.slicebeam.components.BeamAlertDialogBuilder;
import ru.ytkab0bp.slicebeam.components.UnfoldMenu;
import ru.ytkab0bp.slicebeam.events.FlattenModeResetEvent;
import ru.ytkab0bp.slicebeam.events.LongClickTranslationEvent;
import ru.ytkab0bp.slicebeam.events.NeedSnackbarEvent;
import ru.ytkab0bp.slicebeam.events.ObjectsListChangedEvent;
import ru.ytkab0bp.slicebeam.events.SelectedObjectChangedEvent;
import ru.ytkab0bp.slicebeam.recycler.SimpleRecyclerItem;
import ru.ytkab0bp.slicebeam.recycler.SpaceItem;
import ru.ytkab0bp.slicebeam.slic3r.Model;
import ru.ytkab0bp.slicebeam.theme.ThemesRepo;
import ru.ytkab0bp.slicebeam.utils.Vec3d;
import ru.ytkab0bp.slicebeam.utils.ViewUtils;
import ru.ytkab0bp.slicebeam.view.BeamButton;
import ru.ytkab0bp.slicebeam.view.DividerView;
import ru.ytkab0bp.slicebeam.view.PositionScrollView;
import ru.ytkab0bp.slicebeam.view.TextColorImageSpan;

public class OrientationMenu extends ListBedMenu {
    private boolean hasSelection() {
        return fragment.getGlView().getRenderer().getModel() != null && fragment.getGlView().getRenderer().getSelectedObject() != -1;
    }

    @Override
    protected List<SimpleRecyclerItem> onCreateItems(boolean portrait) {
        return Arrays.asList(
                new BedMenuItem(R.string.MenuOrientationArrange, R.drawable.grid_layout_outline_28).onClick(v -> {
                    fragment.getGlView().arrange();
                    fragment.getGlView().queueEvent(() -> {
                        if (fragment.getGlView().getRenderer().invalidateFlattenMode()) {
                            fragment.getGlView().requestRender();
                        }
                    });
                    SliceBeam.EVENT_BUS.fireEvent(new NeedSnackbarEvent(R.string.MenuOrientationArrangeFinished));
                }).setEnabled(fragment.getGlView().getRenderer().getModel() != null),
                new SpaceItem(portrait ? ViewUtils.dp(8) : 0, portrait ? 0 : ViewUtils.dp(8)),
                new BedMenuItem(R.string.MenuOrientationAutoOrient, R.drawable.menu_orientation_auto_28).setEnabled(hasSelection()).onClick(view -> {
                    if (fragment.getGlView().getRenderer().resetFlattenMode()) {
                        fragment.getGlView().requestRender();
                        ((BedMenuItem) adapter.getItems().get(3)).isChecked = false;
                        adapter.notifyItemChanged(3);
                    }

                    fragment.getGlView().queueEvent(() -> {
                        int i = fragment.getGlView().getRenderer().getSelectedObject();
                        fragment.getGlView().getRenderer().getModel().autoOrient(i);
                        // Rotating about the object origin can leave the part off the plate.
                        fragment.getGlView().getRenderer().centerSelectionOnBed();
                        fragment.getGlView().getRenderer().getModel().ensureOnBed(i);
                        fragment.getGlView().getRenderer().invalidateGlModel(i);
                        fragment.getGlView().requestRender();
                    });

                    SliceBeam.EVENT_BUS.fireEvent(new NeedSnackbarEvent(R.string.MenuOrientationAutoOrientDone, Snackbar.LENGTH_SHORT));
                }),
                new BedMenuItem(R.string.MenuOrientationFlatten, R.drawable.menu_orientation_flatten_28).setEnabled(hasSelection()).setCheckable((buttonView, isChecked) -> {
                    fragment.getGlView().getRenderer().setInFlattenMode(isChecked);
                    fragment.getGlView().requestRender();
                }, false),
                new BedMenuItem(R.string.MenuOrientationPosition, R.drawable.menu_orientation_position_28).setEnabled(hasSelection()).onClick(v -> {
                    if (fragment.getGlView().getRenderer().resetFlattenMode()) {
                        fragment.getGlView().requestRender();
                        ((BedMenuItem) adapter.getItems().get(3)).isChecked = false;
                        adapter.notifyItemChanged(3);
                    }
                    fragment.showUnfoldMenu(new PositionMenu(), v);
                }),
                new BedMenuItem(R.string.MenuOrientationRotation, R.drawable.menu_orientation_rotation_28).setEnabled(hasSelection()).onClick(v -> {
                    if (fragment.getGlView().getRenderer().resetFlattenMode()) {
                        fragment.getGlView().requestRender();
                        ((BedMenuItem) adapter.getItems().get(3)).isChecked = false;
                        adapter.notifyItemChanged(3);
                    }
                    fragment.showUnfoldMenu(new RotationMenu(), v);
                })
        );
    }

    @EventHandler(runOnMainThread = true)
    public void onFlattenModeReset(FlattenModeResetEvent e) {
        ((BedMenuItem) adapter.getItems().get(3)).isChecked = false;
        adapter.notifyItemChanged(3);
    }

    @EventHandler(runOnMainThread = true)
    public void onObjectsChanged(ObjectsListChangedEvent e) {
        ((BedMenuItem) adapter.getItems().get(0)).setEnabled(fragment.getGlView().getRenderer().getModel() != null);
        adapter.notifyItemChanged(0);

        for (int i = 2; i <= 5; i++) {
            BedMenuItem item = (BedMenuItem) adapter.getItems().get(i);
            item.setEnabled(hasSelection());
            if (item.isCheckable) {
                item.isChecked = false;
            }
            adapter.notifyItemChanged(i);
        }
    }

    @EventHandler(runOnMainThread = true)
    public void onSelectionChanged(SelectedObjectChangedEvent e) {
        for (int i = 2; i <= 5; i++) {
            BedMenuItem item = (BedMenuItem) adapter.getItems().get(i);
            item.setEnabled(hasSelection());
            if (item.isCheckable) {
                item.isChecked = false;
            }
            adapter.notifyItemChanged(i);
        }
    }

    public final class PositionMenu extends UnfoldMenu {
        private PositionScrollView xTrack, yTrack, zTrack;
        private TextView xTitle, yTitle, zTitle;
        private Vec3d tempVec = new Vec3d();
        private int startedScrollObject;

        public void translateVisual(Double x, Double y, Double z) {
            int j = fragment.getGlView().getRenderer().getSelectedObject();
            if (j == -1) return;
            startedScrollObject = j;

            if (x != null) {
                xTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionXValue, x));
            }
            if (y != null) {
                yTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionYValue, y));
            }
            if (z != null) {
                zTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionZValue, z));
            }

            Model model = fragment.getGlView().getRenderer().getModel();
            model.getTranslation(j, tempVec);

            double dx = 0, dy = 0, dz = 0;
            if (x != null) dx = x - tempVec.x;
            if (y != null) dy = y - tempVec.y;
            if (z != null) dz = z - tempVec.z;

            fragment.getGlView().getRenderer().setSelectionTranslation(dx, dy, dz);
            fragment.getGlView().requestRender();
        }

        private void translate(Double x, Double y, Double z) {
            int j = fragment.getGlView().getRenderer().getSelectedObject();
            if (j == -1) return;

            startedScrollObject = -1;

            fragment.getGlView().queueEvent(() -> {
                Model model = fragment.getGlView().getRenderer().getModel();
                model.getTranslation(j, tempVec);

                double dx = 0, dy = 0, dz = 0;
                if (x != null) {
                    dx = x - tempVec.x;
                    xTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionXValue, x));
                }
                if (y != null) {
                    dy = y - tempVec.y;
                    yTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionYValue, y));
                }
                if (z != null) {
                    dz = z - tempVec.z;
                    zTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionZValue, z));
                }

                model.translate(j, dx, dy, dz);
                fragment.getGlView().getRenderer().setSelectionTranslation(0, 0, 0);
                fragment.getGlView().getRenderer().invalidateGlModel(j);
                fragment.getGlView().requestRender();
            });
            fragment.getGlView().requestRender();
        }

        private CharSequence formatTrackTitle(int res, double value) {
            SpannableStringBuilder sb = SpannableStringBuilder.valueOf(SliceBeam.INSTANCE.getString(res, value));
            sb.append(" d");
            int size = ViewUtils.dp(14);
            Drawable dr = ContextCompat.getDrawable(SliceBeam.INSTANCE, R.drawable.edit_outline_28);
            dr.setTint(ThemesRepo.getColor(android.R.attr.textColorSecondary));
            dr.setBounds(0, 0, size, size);
            sb.setSpan(new TextColorImageSpan(dr, 0), sb.length() - 1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return sb;
        }

        private void showManualEditor(android.view.View source, int title, boolean x, boolean y, boolean z) {
            int j = fragment.getGlView().getRenderer().getSelectedObject();
            if (j == -1) return;

            Model model = fragment.getGlView().getRenderer().getModel();
            model.getTranslation(j, tempVec);

            double current;
            if (x) {
                current = tempVec.x;
            } else if (y) {
                current = tempVec.y;
            } else {
                current = tempVec.z;
            }

            // The label can be clicked while the fragment's view is already gone (the unfold menu
            // recreates it), and getView() then returns null. The view that delivered the click is
            // always alive, so take the context from it.
            Context ctx = source != null ? source.getContext() : (fragment != null ? fragment.getContext() : null);
            if (ctx == null) return;
            FrameLayout fl = new FrameLayout(ctx);
            EditText text = new EditText(ctx);
            text.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
            text.setText(String.format(Locale.ROOT, "%.2f", current));
            text.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
            fl.addView(text, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{
                leftMargin = rightMargin = ViewUtils.dp(21);
            }});

            new BeamAlertDialogBuilder(ctx)
                    .setTitle(title)
                    .setView(fl)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        double value;
                        try {
                            value = Double.parseDouble(text.getText().toString());
                        } catch (NumberFormatException e) {
                            value = current;
                        }
                        Double dx = null, dy = null, dz = null;
                        if (x) xTrack.setCurrentPosition((dx = value).intValue());
                        if (y) yTrack.setCurrentPosition((dy = value).intValue());
                        if (z) zTrack.setCurrentPosition((dz = value).intValue());

                        translate(dx, dy, dz);
                    })
                    .show();
            ViewUtils.postOnMainThread(() -> {
                text.requestFocus();
                InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                imm.showSoftInput(text, 0);
                text.setSelection(text.getText().length());
            }, 200);
        }

        @Override
        protected View onCreateView(Context ctx, boolean portrait) {
            LinearLayout ll = new LinearLayout(ctx);
            ll.setOrientation(LinearLayout.VERTICAL);
            ll.setPadding(0, ViewUtils.dp(12), 0, 0);

            xTitle = new TextView(ctx);
            xTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            xTitle.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
            xTitle.setTextColor(ThemesRepo.getColor(R.attr.xTrackColor));
            xTitle.setGravity(Gravity.CENTER);
            xTitle.setOnClickListener(v -> showManualEditor(v, R.string.MenuOrientationPositionX, true, false, false));
            ll.addView(xTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(20)) {{
                bottomMargin = ViewUtils.dp(4);
            }});

            xTrack = new PositionScrollView(ctx);
            xTrack.setActiveColor(R.attr.xTrackColor);
            xTrack.setProgressListener(integer -> translateVisual(integer.doubleValue(), (double) yTrack.getCurrentPosition(), null));
            xTrack.setListener(integer -> translate(integer.doubleValue(), (double) yTrack.getCurrentPosition(), null));
            ll.addView(xTrack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(80)));

            yTitle = new TextView(ctx);
            yTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            yTitle.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
            yTitle.setTextColor(ThemesRepo.getColor(R.attr.yTrackColor));
            yTitle.setGravity(Gravity.CENTER);
            yTitle.setOnClickListener(v -> showManualEditor(v, R.string.MenuOrientationPositionY, false, true, false));
            ll.addView(yTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(20)) {{
                bottomMargin = ViewUtils.dp(4);
            }});

            yTrack = new PositionScrollView(ctx);
            yTrack.setActiveColor(R.attr.yTrackColor);
            yTrack.setProgressListener(integer -> translateVisual((double) xTrack.getCurrentPosition(), integer.doubleValue(), null));
            yTrack.setListener(integer -> translate((double) xTrack.getCurrentPosition(), integer.doubleValue(), null));
            ll.addView(yTrack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(80)));

            // TODO: Sinking parts are not supported yet, so no reason to show it here
//            zTitle = new TextView(ctx);
//            zTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
//            zTitle.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
//            zTitle.setTextColor(ThemesRepo.getColor(R.attr.zTrackColor));
//            zTitle.setGravity(Gravity.CENTER);
//            zTitle.setOnClickListener(v -> showManualEditor(R.string.MenuOrientationPositionZ, false, true, false));
//            ll.addView(zTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(20)) {{
//                bottomMargin = ViewUtils.dp(4);
//            }});
//
//            zTrack = new PositionScrollView(ctx);
//            zTrack.setActiveColor(R.attr.zTrackColor);
//            zTrack.setProgressListener(integer -> translateVisual((double) xTrack.getCurrentPosition(), (double) yTrack.getCurrentPosition(), integer.doubleValue()));
//            zTrack.setListener(integer -> translate((double) xTrack.getCurrentPosition(), (double) yTrack.getCurrentPosition(), integer.doubleValue()));
//            ll.addView(zTrack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(80)));

            ll.addView(new Space(ctx), new LinearLayout.LayoutParams(0, 0, 1f));

            ll.addView(new DividerView(ctx), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(1f)));
            LinearLayout toolbar = new LinearLayout(ctx);
            toolbar.setPadding(ViewUtils.dp(12), 0, ViewUtils.dp(12), 0);
            toolbar.setOrientation(LinearLayout.HORIZONTAL);
            toolbar.setGravity(Gravity.CENTER_VERTICAL);
            toolbar.setBackground(ViewUtils.createRipple(ThemesRepo.getColor(android.R.attr.colorControlHighlight), 0));
            toolbar.setOnClickListener(v -> dismiss());

            ImageView icon = new ImageView(ctx);
            icon.setImageResource(R.drawable.arrow_left_outline_28);
            icon.setColorFilter(ThemesRepo.getColor(android.R.attr.textColorSecondary));
            toolbar.addView(icon, new LinearLayout.LayoutParams(ViewUtils.dp(28), ViewUtils.dp(28)));

            TextView title = new TextView(ctx);
            title.setText(R.string.MenuOrientationPositionBack);
            title.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
            title.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
            toolbar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) {{
                leftMargin = ViewUtils.dp(12);
            }});
            ll.addView(toolbar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(52)));

            return ll;
        }

        @Override
        public int getRequestedSize(FrameLayout into, boolean portrait) {
            return portrait ? ViewUtils.dp(52) + ViewUtils.dp(80 + 24) * 2 + ViewUtils.dp(12) : (int) (into.getWidth() * 0.5f);
        }

        @Override
        protected void onCreate() {
            super.onCreate();

            SliceBeam.EVENT_BUS.registerListener(this);
            setSelectionValues();
        }

        @Override
        protected void onDestroy() {
            super.onDestroy();

            SliceBeam.EVENT_BUS.unregisterListener(this);
            stopScroll();
        }

        private void setSelectionValues() {
            int j = fragment.getGlView().getRenderer().getSelectedObject();
            if (j == -1) return;

            fragment.getGlView().getRenderer().setSelectionTranslation(0, 0, 0);

            Model model = fragment.getGlView().getRenderer().getModel();
            model.getTranslation(j, tempVec);

            xTrack.setCurrentPosition((int) tempVec.x);
            yTrack.setCurrentPosition((int) tempVec.y);
//            zTrack.setCurrentPosition((int) tempVec.z);

            xTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionXValue, tempVec.x));
            yTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionYValue, tempVec.y));
//            zTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionZValue, tempVec.z));
        }

        private void stopScroll() {
            xTrack.stopScroll();
            yTrack.stopScroll();
//            zTrack.stopScroll();

            if (startedScrollObject != -1) {
                fragment.getGlView().getRenderer().setSelectionTranslation(0, 0, 0);
            }
            startedScrollObject = -1;
        }

        @EventHandler(runOnMainThread = true)
        public void onLongClickTranslation(LongClickTranslationEvent e) {
            if (e.visual) {
                int j = fragment.getGlView().getRenderer().getSelectedObject();
                if (j == -1) return;

                Model model = fragment.getGlView().getRenderer().getModel();
                model.getTranslation(j, tempVec);

                xTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionXValue, tempVec.x + e.x));
                yTitle.setText(formatTrackTitle(R.string.MenuOrientationPositionYValue, tempVec.y + e.y));
                xTrack.setCurrentPosition((int) (tempVec.x + e.x));
                yTrack.setCurrentPosition((int) (tempVec.y + e.y));
            } else {
                setSelectionValues();
            }
        }

        @EventHandler(runOnMainThread = true)
        public void onSelectedObjectChanged(SelectedObjectChangedEvent e) {
            stopScroll();

            if (fragment.getGlView().getRenderer().getSelectedObject() == -1) {
                dismiss();
            } else {
                setSelectionValues();
            }
        }
    }

    public final class RotationMenu extends UnfoldMenu {
        private PositionScrollView xTrack, yTrack, zTrack;
        private TextView xTitle, yTitle, zTitle;
        private Vec3d bbMin = new Vec3d(), bbMax = new Vec3d();
        private int startedScrollObject;

        private void rotateVisual(Double x, Double y, Double z) {
            int j = fragment.getGlView().getRenderer().getSelectedObject();
            if (j == -1) return;
            startedScrollObject = j;

            if (x != null) {
                xTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationXValue, x));
            }
            if (y != null) {
                yTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationYValue, y));
            }
            if (z != null) {
                zTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationZValue, z));
            }

            double dx = 0, dy = 0, dz = 0;
            if (x != null) dx = x;
            if (y != null) dy = y;
            if (z != null) dz = z;

            dx %= 360;
            dy %= 360;
            dz %= 360;

            fragment.getGlView().getRenderer().setSelectionRotation(dx, dy, dz);
            fragment.getGlView().requestRender();
        }

        private void rotate(Double x, Double y, Double z) {
            int j = fragment.getGlView().getRenderer().getSelectedObject();
            if (j == -1) return;

            startedScrollObject = -1;

            fragment.getGlView().queueEvent(() -> {
                Model model = fragment.getGlView().getRenderer().getModel();

                double dx = 0, dy = 0, dz = 0;
                if (x != null) {
                    dx = x;
                    xTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationXValue, 0));
                    xTrack.setCurrentPosition(0);
                }
                if (y != null) {
                    dy = y;
                    yTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationYValue, 0));
                    yTrack.setCurrentPosition(0);
                }
                if (z != null) {
                    dz = z;
                    zTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationZValue, 0));
                    zTrack.setCurrentPosition(0);
                }

                dx %= 360;
                dy %= 360;
                dz %= 360;

                model.rotate(j, Math.toRadians(dx), Math.toRadians(dy), Math.toRadians(dz));
                model.ensureOnBed(j);

                fragment.getGlView().getRenderer().setSelectionRotation(0, 0, 0);
                fragment.getGlView().getRenderer().invalidateGlModel(j);
                fragment.getGlView().requestRender();
            });
            fragment.getGlView().requestRender();
        }

        private CharSequence formatTrackTitle(int res, double value) {
            SpannableStringBuilder sb = SpannableStringBuilder.valueOf(SliceBeam.INSTANCE.getString(res, value));
            sb.append(" d");
            int size = ViewUtils.dp(14);
            Drawable dr = ContextCompat.getDrawable(SliceBeam.INSTANCE, R.drawable.edit_outline_28);
            dr.setTint(ThemesRepo.getColor(android.R.attr.textColorSecondary));
            dr.setBounds(0, 0, size, size);
            sb.setSpan(new TextColorImageSpan(dr, 0), sb.length() - 1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return sb;
        }

        private void showManualEditor(android.view.View source, int title, boolean x, boolean y, boolean z) {
            int j = fragment.getGlView().getRenderer().getSelectedObject();
            if (j == -1) return;

            double current;
            if (x) {
                current = xTrack.getCurrentPosition();
            } else if (y) {
                current = yTrack.getCurrentPosition();
            } else {
                current = zTrack.getCurrentPosition();
            }

            // The label can be clicked while the fragment's view is already gone (the unfold menu
            // recreates it), and getView() then returns null. The view that delivered the click is
            // always alive, so take the context from it.
            Context ctx = source != null ? source.getContext() : (fragment != null ? fragment.getContext() : null);
            if (ctx == null) return;
            FrameLayout fl = new FrameLayout(ctx);
            EditText text = new EditText(ctx);
            text.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
            text.setText(String.format(Locale.ROOT, "%.2f", current));
            text.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
            fl.addView(text, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{
                leftMargin = rightMargin = ViewUtils.dp(21);
            }});

            new BeamAlertDialogBuilder(ctx)
                    .setTitle(title)
                    .setView(fl)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        double value;
                        try {
                            value = Double.parseDouble(text.getText().toString());
                        } catch (NumberFormatException e) {
                            value = current;
                        }
                        Double dx = null, dy = null, dz = null;
                        if (x) xTrack.setCurrentPosition((dx = value).intValue());
                        if (y) yTrack.setCurrentPosition((dy = value).intValue());
                        if (z) zTrack.setCurrentPosition((dz = value).intValue());

                        rotateVisual(dx, dy, dz);
                    })
                    .show();
            ViewUtils.postOnMainThread(() -> {
                text.requestFocus();
                InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                imm.showSoftInput(text, 0);
                text.setSelection(text.getText().length());
            }, 200);
        }

        @Override
        protected View onCreateView(Context ctx, boolean portrait) {
            LinearLayout ll = new LinearLayout(ctx);
            ll.setOrientation(LinearLayout.VERTICAL);
            ll.setPadding(0, ViewUtils.dp(12), 0, 0);

            xTitle = new TextView(ctx);
            xTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            xTitle.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
            xTitle.setTextColor(ThemesRepo.getColor(R.attr.xTrackColor));
            xTitle.setGravity(Gravity.CENTER);
            xTitle.setOnClickListener(v -> showManualEditor(v, R.string.MenuOrientationRotationX, true, false, false));
            ll.addView(xTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(20)) {{
                bottomMargin = ViewUtils.dp(4);
            }});

            xTrack = new PositionScrollView(ctx);
            xTrack.setActiveColor(R.attr.xTrackColor);
            xTrack.setProgressListener(integer -> rotateVisual(integer.doubleValue(), (double) yTrack.getCurrentPosition(), (double) zTrack.getCurrentPosition()));
            ll.addView(xTrack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(80)));

            yTitle = new TextView(ctx);
            yTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            yTitle.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
            yTitle.setTextColor(ThemesRepo.getColor(R.attr.yTrackColor));
            yTitle.setGravity(Gravity.CENTER);
            yTitle.setOnClickListener(v -> showManualEditor(v, R.string.MenuOrientationRotationY, false, true, false));
            ll.addView(yTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(20)) {{
                bottomMargin = ViewUtils.dp(4);
            }});

            yTrack = new PositionScrollView(ctx);
            yTrack.setActiveColor(R.attr.yTrackColor);
            yTrack.setProgressListener(integer -> rotateVisual((double) xTrack.getCurrentPosition(), integer.doubleValue(), (double) zTrack.getCurrentPosition()));
            ll.addView(yTrack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(80)));

            zTitle = new TextView(ctx);
            zTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            zTitle.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
            zTitle.setTextColor(ThemesRepo.getColor(R.attr.zTrackColor));
            zTitle.setGravity(Gravity.CENTER);
            zTitle.setOnClickListener(v -> showManualEditor(v, R.string.MenuOrientationRotationZ, false, false, true));
            ll.addView(zTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(20)) {{
                bottomMargin = ViewUtils.dp(4);
            }});

            zTrack = new PositionScrollView(ctx);
            zTrack.setActiveColor(R.attr.zTrackColor);
            zTrack.setProgressListener(integer -> rotateVisual((double) xTrack.getCurrentPosition(), (double) yTrack.getCurrentPosition(), integer.doubleValue()));
            ll.addView(zTrack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(80)));

            ll.addView(new Space(ctx), new LinearLayout.LayoutParams(0, 0, 1f));

            BeamButton btn = new BeamButton(ctx);
            btn.setText(R.string.MenuOrientationRotationApply);
            btn.setOnClickListener(v -> rotate((double) xTrack.getCurrentPosition(), (double) yTrack.getCurrentPosition(), (double) zTrack.getCurrentPosition()));
            if (portrait) {
                ll.addView(btn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(48)) {{
                    leftMargin = rightMargin = ViewUtils.dp(12);
                    topMargin = bottomMargin = ViewUtils.dp(4);
                }});
            }

            ll.addView(new DividerView(ctx), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(1f)));
            LinearLayout toolbar = new LinearLayout(ctx);
            toolbar.setPadding(ViewUtils.dp(12), 0, ViewUtils.dp(portrait ? 12 : 4), 0);
            toolbar.setOrientation(LinearLayout.HORIZONTAL);
            toolbar.setGravity(Gravity.CENTER_VERTICAL);
            toolbar.setBackground(ViewUtils.createRipple(ThemesRepo.getColor(android.R.attr.colorControlHighlight), 0));
            toolbar.setOnClickListener(v -> dismiss());

            ImageView icon = new ImageView(ctx);
            icon.setImageResource(R.drawable.arrow_left_outline_28);
            icon.setColorFilter(ThemesRepo.getColor(android.R.attr.textColorSecondary));
            toolbar.addView(icon, new LinearLayout.LayoutParams(ViewUtils.dp(28), ViewUtils.dp(28)));


            TextView title = new TextView(ctx);
            title.setText(R.string.MenuOrientationPositionBack);
            title.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
            title.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
            toolbar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) {{
                leftMargin = ViewUtils.dp(12);
            }});
            ll.addView(toolbar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewUtils.dp(52)));

            if (!portrait) {
                toolbar.addView(btn, new LinearLayout.LayoutParams(0, ViewUtils.dp(42), 1f) {{
                    leftMargin = ViewUtils.dp(12);
                }});
            }

            return ll;
        }

        @Override
        public int getRequestedSize(FrameLayout into, boolean portrait) {
            return portrait ? ViewUtils.dp(52) + ViewUtils.dp(56) + ViewUtils.dp(80 + 24) * 3 + ViewUtils.dp(12) : (int) (into.getWidth() * 0.5f);
        }

        @Override
        protected void onCreate() {
            super.onCreate();

            SliceBeam.EVENT_BUS.registerListener(this);
            setSelectionValues();
        }

        @Override
        protected void onDestroy() {
            super.onDestroy();

            SliceBeam.EVENT_BUS.unregisterListener(this);
            stopScroll();
        }

        private void setSelectionValues() {
            int j = fragment.getGlView().getRenderer().getSelectedObject();
            if (j == -1) return;

            fragment.getGlView().getRenderer().setSelectionTranslation(0, 0, 0);

            xTrack.setCurrentPosition(0);
            yTrack.setCurrentPosition(0);
            zTrack.setCurrentPosition(0);

            xTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationXValue, 0));
            yTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationYValue, 0));
            zTitle.setText(formatTrackTitle(R.string.MenuOrientationRotationZValue, 0));
        }

        private void stopScroll() {
            xTrack.stopScroll();
            yTrack.stopScroll();
            zTrack.stopScroll();

            if (startedScrollObject != -1) {
                fragment.getGlView().getRenderer().setSelectionRotation(0, 0, 0);
            }
            startedScrollObject = -1;
        }

        @Override
        public void dismiss() {
            super.dismiss();

            fragment.getGlView().getRenderer().setSelectionRotation(0, 0, 0);
            fragment.getGlView().requestRender();
        }

        @EventHandler(runOnMainThread = true)
        public void onSelectedObjectChanged(SelectedObjectChangedEvent e) {
            stopScroll();

            if (fragment.getGlView().getRenderer().getSelectedObject() == -1) {
                dismiss();
            } else {
                setSelectionValues();
            }
        }
    }
}
