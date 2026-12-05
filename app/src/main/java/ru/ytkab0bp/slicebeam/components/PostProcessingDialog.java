package ru.ytkab0bp.slicebeam.components;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import ru.ytkab0bp.slicebeam.MainActivity;
import ru.ytkab0bp.slicebeam.R;
import ru.ytkab0bp.slicebeam.theme.ThemesRepo;
import ru.ytkab0bp.slicebeam.utils.PostProcessing;
import ru.ytkab0bp.slicebeam.utils.ViewUtils;

/**
 * Editor for the post-processing pipeline (executable, script, arguments).
 *
 * Lives in the Print settings' "Others" page next to the other G-code output options. All colours
 * are taken from the active theme: the platform defaults for {@link TextView}/{@link EditText} are
 * dark text, which is unreadable on the dark dialog surface.
 */
public final class PostProcessingDialog {
    private PostProcessingDialog() {}

    public static void show(Context ctx) {
        if (ctx == null) return;

        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ViewUtils.dp(20);
        box.setPadding(pad, ViewUtils.dp(8), pad, 0);

        TextView title = new TextView(ctx);
        title.setText("Post-processing");
        title.setTextSize(20);
        title.setTextColor(textPrimary);
        title.setPadding(0, 0, 0, ViewUtils.dp(4));
        box.addView(title);

        final boolean[] enabled = {PostProcessing.isEnabled()};
        final int[] mode = {PostProcessing.getInterpreterMode()};

        Switch sw = new Switch(ctx);
        sw.setText("Run script after slicing");
        sw.setTextColor(textPrimary);
        sw.setChecked(enabled[0]);
        sw.setOnCheckedChangeListener((b, v) -> enabled[0] = v);
        box.addView(sw);

        TextView exec = new TextView(ctx);
        exec.setTextColor(textPrimary);
        exec.setPadding(0, ViewUtils.dp(12), 0, 0);
        final Runnable[] refreshExec = new Runnable[1];
        refreshExec[0] = () -> exec.setText("Executable: " + PostProcessing.interpreterLabel(ctx, mode[0]) + "\nTap to change");
        refreshExec[0].run();
        exec.setOnClickListener(v -> {
            mode[0] = (mode[0] + 1) % 3;
            refreshExec[0].run();
        });
        box.addView(exec);

        TextView interpLabel = new TextView(ctx);
        interpLabel.setText("Interpreter path (standalone only)");
        interpLabel.setTextColor(textSecondary);
        interpLabel.setPadding(0, ViewUtils.dp(12), 0, 0);
        box.addView(interpLabel);

        EditText interpPath = new EditText(ctx);
        interpPath.setText(PostProcessing.getInterpreterPath());
        interpPath.setHint("/data/local/tmp/python3");
        interpPath.setTextColor(textPrimary);
        interpPath.setHintTextColor(textSecondary);
        interpPath.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(interpPath);

        TextView script = new TextView(ctx);
        script.setTextColor(textPrimary);
        script.setPadding(0, ViewUtils.dp(12), 0, 0);
        String sp = PostProcessing.getScriptPath();
        script.setText("Script: " + (sp.isEmpty() ? "tap to choose…" : sp));
        box.addView(script);

        TextView argsLabel = new TextView(ctx);
        argsLabel.setText("Arguments");
        argsLabel.setTextColor(textSecondary);
        argsLabel.setPadding(0, ViewUtils.dp(12), 0, 0);
        box.addView(argsLabel);

        EditText args = new EditText(ctx);
        args.setText(PostProcessing.getArguments());
        args.setHint("--temperature 210");
        args.setTextColor(textPrimary);
        args.setHintTextColor(textSecondary);
        args.setInputType(InputType.TYPE_CLASS_TEXT);
        box.addView(args);

        TextView hint = new TextView(ctx);
        hint.setTextColor(textSecondary);
        hint.setTextSize(12);
        hint.setPadding(0, ViewUtils.dp(12), 0, 0);
        hint.setText("The exported g-code path is appended as the last argument.\n"
                + "Bundled interpreter: CPython 3.10.12 for Android arm64 (standard library unpacked on "
                + "first run). The build has no ssl/sqlite3/zlib modules, so scripts must not need the "
                + "network or those libraries.");
        box.addView(hint);

        AlertDialog dlg = new BeamAlertDialogBuilder(ctx)
                
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    save(enabled[0], mode[0], interpPath, args);
                })
                .setNeutralButton("Test", (d, w) -> {
                    save(enabled[0], mode[0], interpPath, args);
                    runTest(ctx);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        // The picker launches from the activity, so persist the current edit first: the dialog is
        // gone by the time the result arrives.
        script.setOnClickListener(v -> {
            save(enabled[0], mode[0], interpPath, args);
            dlg.dismiss();
            try {
                android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                if (ctx instanceof MainActivity) {
                    ((MainActivity) ctx).startActivityForResult(i, MainActivity.REQUEST_CODE_PP_SCRIPT);
                } else {
                    ((android.app.Activity) ctx).startActivityForResult(i, MainActivity.REQUEST_CODE_PP_SCRIPT);
                }
            } catch (Exception e) {
                Toast.makeText(ctx, "No file picker available", Toast.LENGTH_SHORT).show();
            }
        });

        dlg.show();
    }

    private static void save(boolean enabled, int mode, EditText interpPath, EditText args) {
        PostProcessing.setEnabled(enabled);
        PostProcessing.setInterpreterMode(mode);
        PostProcessing.setInterpreterPath(interpPath.getText().toString().trim());
        PostProcessing.setArguments(args.getText().toString());
    }

    private static void runTest(Context ctx) {
        String unavailable = PostProcessing.explainUnavailable(ctx);
        if (unavailable != null) {
            new BeamAlertDialogBuilder(ctx)
                    .setTitle("Post-processing unavailable")
                    .setMessage(unavailable)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        new Thread(() -> {
            java.io.File tmp;
            try {
                tmp = java.io.File.createTempFile("pp-test", ".gcode", ctx.getCacheDir());
                try (java.io.OutputStream os = new java.io.FileOutputStream(tmp)) {
                    os.write("; post-processing test\nG28\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            } catch (Exception e) {
                ViewUtils.postOnMainThread(() -> new BeamAlertDialogBuilder(ctx)
                        .setTitle("Post-processing failed").setMessage(e.toString())
                        .setPositiveButton(android.R.string.ok, null).show());
                return;
            }
            PostProcessing.Result r = PostProcessing.run(ctx, tmp);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            ViewUtils.postOnMainThread(() -> new BeamAlertDialogBuilder(ctx)
                    .setTitle(r.ok ? "Post-processing OK" : "Post-processing failed")
                    .setMessage((r.error == null ? "" : r.error + "\n\n") + r.output)
                    .setPositiveButton(android.R.string.ok, null)
                    .show());
        }, "pp-test").start();
    }
}
