package ru.ytkab0bp.slicebeam.fragment;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import ru.ytkab0bp.slicebeam.R;
import ru.ytkab0bp.slicebeam.components.BeamAlertDialogBuilder;
import ru.ytkab0bp.slicebeam.navigation.Fragment;
import ru.ytkab0bp.slicebeam.remote.RemotePrinterProfile;
import ru.ytkab0bp.slicebeam.remote.RemoteProvider;
import ru.ytkab0bp.slicebeam.remote.RemoteProviderRegistry;
import ru.ytkab0bp.slicebeam.theme.ThemesRepo;
import ru.ytkab0bp.slicebeam.utils.ViewUtils;

/**
 * Remote control tab.
 *
 * The screen knows nothing about concrete backends: it asks the registry for the providers that
 * accept the project's current printer and renders whatever they expose. Stubs report
 * {@link RemoteProvider#isImplemented()} false and are shown as unavailable, so an ecosystem that
 * is not ported yet is visible instead of silently missing.
 */
public class RemoteFragment extends Fragment {
    private final RemoteProvider[] active = new RemoteProvider[1];
    private TextView stateView;

    @Override
    public View onCreateView(Context ctx) {
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = ViewUtils.dp(16);
        root.setPadding(pad, pad, pad, ViewUtils.dp(32));
        scroll.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        RemotePrinterProfile profile = RemotePrinterProfile.loadCurrent(ctx);
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        TextView printer = new TextView(ctx);
        printer.setText("Printer: " + profile);
        printer.setTextSize(16);
        printer.setTextColor(textPrimary);
        printer.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
        root.addView(printer);

        TextView subtitle = new TextView(ctx);
        subtitle.setText("Remote control backends available for this printer");
        subtitle.setTextSize(12);
        subtitle.setTextColor(textSecondary);
        subtitle.setPadding(0, ViewUtils.dp(4), 0, ViewUtils.dp(16));
        root.addView(subtitle);

        List<RemoteProvider> providers = RemoteProviderRegistry.forProfile(profile);
        if (providers.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText(profile.isEmpty()
                    ? "Select a printer profile in the Printer tab to see remote options."
                    : "No remote backend is implemented yet for this printer.");
            empty.setTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
            empty.setPadding(0, ViewUtils.dp(24), 0, 0);
            root.addView(empty);
            return scroll;
        }

        for (RemoteProvider p : providers) {
            root.addView(buildProviderCard(ctx, p, profile));
        }
        return scroll;
    }

    private View buildProviderCard(Context ctx, RemoteProvider provider, RemotePrinterProfile profile) {
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);
        final boolean cloud = provider instanceof ru.ytkab0bp.slicebeam.remote.BambuCloudProvider;

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        int inner = ViewUtils.dp(14);
        card.setPadding(inner, inner, inner, inner);
        card.setBackgroundResource(R.drawable.bottom_sheet_rounded_background);
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ThemesRepo.getColor(R.attr.dialogBackground)));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = ViewUtils.dp(12);
        card.setLayoutParams(cardLp);

        TextView title = new TextView(ctx);
        title.setText(provider.displayName());
        title.setTextSize(16);
        title.setTextColor(textPrimary);
        title.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
        card.addView(title);

        if (!provider.isImplemented()) {
            TextView reason = new TextView(ctx);
            reason.setText(provider.unavailableReason());
            reason.setTextSize(12);
            reason.setTextColor(textSecondary);
            reason.setPadding(0, ViewUtils.dp(6), 0, 0);
            card.addView(reason);
            return card;
        }

        RemoteProvider.RemoteConnectionSettings saved = RemoteProviderRegistry.loadSettings(provider.id());
        final EditText[] host = {null}, port = {null}, serial = {null}, code = {null};

        if (!cloud) {
            host[0] = field(ctx, card, "Host / IP", saved.host);
            port[0] = field(ctx, card, "Port", String.valueOf(saved.port));
            serial[0] = field(ctx, card, "Serial", saved.serial);
            code[0] = field(ctx, card, "Access code", saved.accessCode);
            if (profile.serial != null && !profile.serial.isEmpty() && serial[0].getText().length() == 0)
                serial[0].setText(profile.serial);
            if (profile.host != null && !profile.host.isEmpty() && host[0].getText().length() == 0)
                host[0].setText(profile.host);
        } else {
            TextView account = new TextView(ctx);
            account.setText(ru.ytkab0bp.slicebeam.remote.BambuCloudProvider.isSignedIn()
                    ? "Signed in as " + ru.ytkab0bp.slicebeam.remote.BambuCloudProvider.signedInAccount()
                    : "Not signed in");
            account.setTextSize(13);
            account.setTextColor(textSecondary);
            account.setPadding(0, ViewUtils.dp(8), 0, ViewUtils.dp(4));
            card.addView(account);

            LinearLayout authRow = new LinearLayout(ctx);
            authRow.setOrientation(LinearLayout.HORIZONTAL);
            Button signIn = button(ctx, "Sign in");
            signIn.setOnClickListener(v -> promptSignIn(ctx));
            authRow.addView(signIn, weight());
            Button signOut = button(ctx, "Sign out");
            signOut.setOnClickListener(v -> {
                ru.ytkab0bp.slicebeam.remote.BambuCloudProvider.signOut();
                android.widget.Toast.makeText(ctx, "Signed out", android.widget.Toast.LENGTH_SHORT).show();
            });
            authRow.addView(signOut, weight());
            card.addView(authRow);

            TextView note = new TextView(ctx);
            note.setText("Uses your Bambu account over the cloud broker (the same path the desktop plugin takes). "
                    + "No camera feed: the TUTK tunnel is not implemented.");
            note.setTextSize(11);
            note.setTextColor(textSecondary);
            note.setPadding(0, ViewUtils.dp(6), 0, 0);
            card.addView(note);
        }

        TextView state = new TextView(ctx);
        state.setText("Disconnected");
        state.setTextSize(12);
        state.setTextColor(textPrimary);
        state.setPadding(0, ViewUtils.dp(10), 0, 0);
        card.addView(state);

        RemoteProvider.Listener listener = new RemoteProvider.Listener() {
            @Override public void onStateChanged(RemoteProvider.State s, String detail) {
                ViewUtils.postOnMainThread(() -> state.setText(detail == null ? s.name() : detail));
            }

            @Override public void onStatus(RemoteProvider.Status st) {
                ViewUtils.postOnMainThread(() -> state.setText(formatStatus(st)));
            }
        };

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, ViewUtils.dp(10), 0, 0);
        card.addView(actions);

        Button connect = button(ctx, "Connect");
        connect.setOnClickListener(v -> {
            RemoteProvider.RemoteConnectionSettings s = new RemoteProvider.RemoteConnectionSettings();
            if (!cloud) {
                s.host = host[0].getText().toString().trim();
                try { s.port = Integer.parseInt(port[0].getText().toString().trim()); } catch (NumberFormatException ignored) { }
                s.serial = serial[0].getText().toString().trim();
                s.accessCode = code[0].getText().toString().trim();
                RemoteProviderRegistry.saveSettings(provider.id(), s);
            } else {
                s.serial = profile.serial;
            }
            provider.connect(ctx, profile, s, listener);
        });
        actions.addView(connect, weight());

        Button disconnect = button(ctx, "Disconnect");
        disconnect.setOnClickListener(v -> provider.disconnect());
        actions.addView(disconnect, weight());

        for (RemoteProvider.Command cmd : provider.supportedCommands()) {
            Button b = button(ctx, label(cmd));
            b.setOnClickListener(v -> provider.sendCommand(cmd, listener));
            card.addView(b, fullWidth());
        }

        if (cloud) {
            final ru.ytkab0bp.slicebeam.remote.BambuCloudProvider cp =
                    (ru.ytkab0bp.slicebeam.remote.BambuCloudProvider) provider;
            Button nozzle = button(ctx, "Set nozzle temperature");
            nozzle.setOnClickListener(v -> promptNumber(ctx, "Nozzle target (\u00b0C)", value ->
                    cp.setTemperature(value, -1, listener)));
            card.addView(nozzle, fullWidth());

            Button bed = button(ctx, "Set bed temperature");
            bed.setOnClickListener(v -> promptNumber(ctx, "Bed target (\u00b0C)", value ->
                    cp.setTemperature(-1, value, listener)));
            card.addView(bed, fullWidth());

            Button filament = button(ctx, "Set filament preset (AMS slot 1)");
            filament.setOnClickListener(v -> promptFilament(ctx, cp, listener));
            card.addView(filament, fullWidth());
        }
        return card;
    }

    /** Email + code or email + password sign-in against the Bambu account service. */
    private void promptSignIn(Context ctx) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ViewUtils.dp(20);
        box.setPadding(pad, ViewUtils.dp(8), pad, 0);

        EditText email = new EditText(ctx);
        email.setHint("Bambu account e-mail");
        email.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        email.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        box.addView(email);

        EditText password = new EditText(ctx);
        password.setHint("Password (leave empty to receive a login code)");
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        password.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        box.addView(password);

        new BeamAlertDialogBuilder(ctx)
                .setTitle("Sign in to Bambu")
                .setView(box)
                .setPositiveButton("Continue", (d, w) -> {
                    String mail = email.getText().toString().trim();
                    String pass = password.getText().toString();
                    if (mail.isEmpty()) {
                        android.widget.Toast.makeText(ctx, "Enter your e-mail", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!pass.isEmpty()) {
                        runAsync(ctx, () -> ru.ytkab0bp.slicebeam.remote.BambuCloudProvider.signIn(mail, pass, false),
                                err -> {
                                    if (err == null) {
                                        android.widget.Toast.makeText(ctx, "Signed in", android.widget.Toast.LENGTH_SHORT).show();
                                    } else if (ru.ytkab0bp.slicebeam.remote.BambuCloudProvider.CODE_REQUIRED.equals(err)) {
                                        promptCode(ctx, mail);
                                    } else {
                                        showError(ctx, "Sign-in failed", err);
                                    }
                                });
                    } else {
                        runAsync(ctx, () -> ru.ytkab0bp.slicebeam.remote.BambuCloudProvider.requestCode(mail), err -> {
                            if (err != null) { showError(ctx, "Could not request a code", err); return; }
                            if (ru.ytkab0bp.slicebeam.remote.BambuCloudProvider.isSignedIn()) {
                                android.widget.Toast.makeText(ctx, "Signed in", android.widget.Toast.LENGTH_SHORT).show();
                                return;
                            }
                            promptCode(ctx, mail);
                        });
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void promptCode(Context ctx, String mail) {
        EditText code = new EditText(ctx);
        code.setHint("Code from the e-mail");
        code.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        code.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        code.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));

        LinearLayout box = new LinearLayout(ctx);
        box.setPadding(ViewUtils.dp(20), ViewUtils.dp(8), ViewUtils.dp(20), 0);
        box.addView(code);

        new BeamAlertDialogBuilder(ctx)
                .setTitle("Enter the login code")
                .setView(box)
                .setPositiveButton("Sign in", (d, w) -> runAsync(ctx,
                        () -> ru.ytkab0bp.slicebeam.remote.BambuCloudProvider.signIn(mail, code.getText().toString().trim(), true),
                        err -> {
                            if (err == null) android.widget.Toast.makeText(ctx, "Signed in", android.widget.Toast.LENGTH_SHORT).show();
                            else showError(ctx, "Sign-in failed", err);
                        }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void promptNumber(Context ctx, String title, java.util.function.IntConsumer onValue) {
        EditText input = new EditText(ctx);
        input.setHint("e.g. 220");
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        input.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        LinearLayout box = new LinearLayout(ctx);
        box.setPadding(ViewUtils.dp(20), ViewUtils.dp(8), ViewUtils.dp(20), 0);
        box.addView(input);

        new BeamAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("Apply", (d, w) -> {
                    try {
                        onValue.accept(Integer.parseInt(input.getText().toString().trim()));
                    } catch (NumberFormatException e) {
                        android.widget.Toast.makeText(ctx, "Enter a number", android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Generic Bambu filament presets; the firmware matches by tray_info_idx. */
    private void promptFilament(Context ctx, ru.ytkab0bp.slicebeam.remote.BambuCloudProvider provider,
                                RemoteProvider.Listener listener) {
        final String[] names = {"PLA Basic", "PETG Basic", "ABS", "TPU"};
        final String[] idx = {"GFA00", "GFG00", "GFB00", "GFU00"};
        final String[] types = {"PLA", "PETG", "ABS", "TPU"};
        final int[] tmin = {190, 220, 240, 200};
        final int[] tmax = {230, 260, 270, 240};
        final String color = "FFFFFFFF";

        new BeamAlertDialogBuilder(ctx)
                .setTitle("Filament preset")
                .setItems(names, (d, which) -> provider.setFilamentPreset(0, 0, idx[which], types[which],
                        color, tmin[which], tmax[which], listener))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private interface AsyncResult {
        void onDone(String error);
    }

    /** Runs blocking provider work off the UI thread and reports back on it. */
    private static void runAsync(Context ctx, java.util.concurrent.Callable<String> work, AsyncResult done) {
        new Thread(() -> {
            String err;
            try {
                err = work.call();
            } catch (Exception e) {
                err = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String result = err;
            ViewUtils.postOnMainThread(() -> done.onDone(result));
        }, "bambu-auth").start();
    }

    private static void showError(Context ctx, String title, String message) {
        new BeamAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static String formatStatus(RemoteProvider.Status s) {
        if (s == null) return "No status yet";
        StringBuilder sb = new StringBuilder();
        sb.append(s.state.isEmpty() ? "?" : s.state);
        if (s.progress > 0) sb.append(" · ").append(s.progress).append('%');
        sb.append(" · nozzle ").append(Math.round(s.nozzleTemp)).append('/').append(Math.round(s.nozzleTarget)).append('°');
        sb.append(" · bed ").append(Math.round(s.bedTemp)).append('/').append(Math.round(s.bedTarget)).append('°');
        if (!s.jobName.isEmpty()) sb.append(" · ").append(s.jobName);
        if (s.remainingMinutes > 0) sb.append(" · ").append(s.remainingMinutes).append(" min left");
        return sb.toString();
    }

    private static String label(RemoteProvider.Command cmd) {
        switch (cmd) {
            case PAUSE: return "Pause";
            case RESUME: return "Resume";
            case STOP: return "Stop";
            case LIGHT_ON: return "Light on";
            case LIGHT_OFF: return "Light off";
            default: return cmd.name();
        }
    }

    private static EditText field(Context ctx, LinearLayout parent, String hint, String value) {
        TextView label = new TextView(ctx);
        label.setText(hint);
        label.setTextSize(12);
        label.setTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        label.setPadding(0, ViewUtils.dp(8), 0, 0);
        parent.addView(label);
        EditText e = new EditText(ctx);
        e.setHint(hint);
        e.setText(value);
        e.setTextSize(14);
        e.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        e.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        e.setSingleLine(true);
        parent.addView(e);
        return e;
    }

    private static Button button(Context ctx, String text) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        return b;
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private static LinearLayout.LayoutParams fullWidth() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ViewUtils.dp(6);
        return lp;
    }
}
