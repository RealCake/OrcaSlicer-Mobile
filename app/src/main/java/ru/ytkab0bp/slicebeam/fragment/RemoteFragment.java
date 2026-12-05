package ru.ytkab0bp.slicebeam.fragment;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;

import ru.ytkab0bp.slicebeam.R;
import ru.ytkab0bp.slicebeam.components.BeamAlertDialogBuilder;
import ru.ytkab0bp.slicebeam.navigation.Fragment;
import ru.ytkab0bp.slicebeam.remote.BambuCloudProvider;
import ru.ytkab0bp.slicebeam.remote.BambuLanProvider;
import ru.ytkab0bp.slicebeam.remote.RemotePrinterProfile;
import ru.ytkab0bp.slicebeam.remote.RemoteProvider;
import ru.ytkab0bp.slicebeam.remote.RemoteProviderRegistry;
import ru.ytkab0bp.slicebeam.theme.ThemesRepo;
import ru.ytkab0bp.slicebeam.utils.ViewUtils;

/**
 * Remote control tab.
 *
 * Backends come from {@link RemoteProviderRegistry}, so the screen knows no concrete transport.
 * Bambu LAN and Bambu Cloud are two providers for the same printer, so they share one card with a
 * connection dropdown instead of two competing blocks: only the selected transport's fields are
 * shown, and Connect/Disconnect plus the controls act on it.
 *
 * Dialogs are non-cancelable on purpose: an accidental tap outside (or Back) must not throw away a
 * half-typed login, so Cancel is the only way out.
 */
public class RemoteFragment extends Fragment {
    private static final int MODE_LAN = 0;
    private static final int MODE_CLOUD = 1;

    private RemoteProvider active;

    @Override
    public View onCreateView(Context ctx) {
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = ViewUtils.dp(16);
        root.setPadding(pad, pad, pad, ViewUtils.dp(32));
        scroll.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        RemotePrinterProfile profile = RemotePrinterProfile.loadCurrent(ctx);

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
            empty.setTextColor(textSecondary);
            empty.setPadding(0, ViewUtils.dp(24), 0, 0);
            root.addView(empty);
            return scroll;
        }

        RemoteProvider lan = null, cloud = null;
        List<RemoteProvider> others = new ArrayList<>();
        for (RemoteProvider p : providers) {
            if (p instanceof BambuLanProvider) lan = p;
            else if (p instanceof BambuCloudProvider) cloud = p;
            else others.add(p);
        }
        if (lan != null || cloud != null) root.addView(buildBambuCard(ctx, profile, lan, cloud));
        for (RemoteProvider p : others) root.addView(buildGenericCard(ctx, p, profile));

        return scroll;
    }

    // ------------------------------------------------------------------ unified Bambu card

    private View buildBambuCard(Context ctx, RemotePrinterProfile profile,
                                RemoteProvider lan, RemoteProvider cloud) {
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        LinearLayout card = card(ctx);
        TextView title = new TextView(ctx);
        title.setText(profile.isEmpty() ? "Bambu Lab" : profile.toString());
        title.setTextSize(16);
        title.setTextColor(textPrimary);
        title.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
        card.addView(title);

        final int[] mode = {lan != null ? MODE_LAN : MODE_CLOUD};

        TextView modeRow = new TextView(ctx);
        modeRow.setTextSize(14);
        modeRow.setTextColor(textPrimary);
        modeRow.setPadding(0, ViewUtils.dp(10), 0, ViewUtils.dp(6));

        LinearLayout cloudBox = new LinearLayout(ctx);
        cloudBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout lanBox = new LinearLayout(ctx);
        lanBox.setOrientation(LinearLayout.VERTICAL);

        Runnable refreshMode = () -> {
            modeRow.setText("Connection: "
                    + (mode[0] == MODE_LAN ? "LAN (access code)" : "Bambu Cloud (account)") + "   \u25be");
            lanBox.setVisibility(mode[0] == MODE_LAN ? View.VISIBLE : View.GONE);
            cloudBox.setVisibility(mode[0] == MODE_CLOUD ? View.VISIBLE : View.GONE);
        };
        refreshMode.run();
        modeRow.setOnClickListener(v -> {
            if (lan == null || cloud == null) return;
            String[] items = {"LAN (access code)", "Bambu Cloud (account)"};
            // A picker is not data entry: it stays dismissible and carries an explicit Cancel.
            new BeamAlertDialogBuilder(ctx)
                    .setTitle("Connection")
                    .setItems(items, (d, which) -> {
                        mode[0] = which;
                        refreshMode.run();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        card.addView(modeRow);

        RemoteProvider.RemoteConnectionSettings saved = RemoteProviderRegistry.loadSettings("bambu-lan");
        EditText host = field(ctx, lanBox, "Host / IP", saved.host);
        EditText port = field(ctx, lanBox, "Port", String.valueOf(saved.port));
        EditText serial = field(ctx, lanBox, "Serial", saved.serial);
        EditText accessCode = field(ctx, lanBox, "Access code", saved.accessCode);
        if (!profile.serial.isEmpty() && serial.getText().length() == 0) serial.setText(profile.serial);
        if (!profile.host.isEmpty() && host.getText().length() == 0) host.setText(profile.host);
        card.addView(lanBox);

        TextView account = new TextView(ctx);
        account.setTextSize(13);
        account.setTextColor(textSecondary);
        account.setPadding(0, ViewUtils.dp(8), 0, ViewUtils.dp(4));
        Runnable refreshAccount = () -> account.setText(BambuCloudProvider.isSignedIn()
                ? "Signed in as " + BambuCloudProvider.signedInAccount()
                : "Not signed in — use Sign in below");
        refreshAccount.run();
        cloudBox.addView(account);

        LinearLayout authRow = new LinearLayout(ctx);
        authRow.setOrientation(LinearLayout.HORIZONTAL);
        Button signIn = button(ctx, "Sign in");
        signIn.setOnClickListener(v -> promptSignIn(ctx, refreshAccount));
        authRow.addView(signIn, weight());
        Button signOut = button(ctx, "Sign out");
        signOut.setOnClickListener(v -> {
            BambuCloudProvider.signOut();
            refreshAccount.run();
            Toast.makeText(ctx, "Signed out", Toast.LENGTH_SHORT).show();
        });
        authRow.addView(signOut, weight());
        cloudBox.addView(authRow);

        TextView noCamera = new TextView(ctx);
        noCamera.setText("Cloud control goes through the account broker. No camera feed: the TUTK tunnel is not implemented.");
        noCamera.setTextSize(11);
        noCamera.setTextColor(textSecondary);
        noCamera.setPadding(0, ViewUtils.dp(6), 0, 0);
        cloudBox.addView(noCamera);
        card.addView(cloudBox);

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
            RemoteProvider p = mode[0] == MODE_LAN ? lan : cloud;
            if (p == null) {
                Toast.makeText(ctx, "This transport is not available", Toast.LENGTH_SHORT).show();
                return;
            }
            RemoteProvider.RemoteConnectionSettings s = new RemoteProvider.RemoteConnectionSettings();
            if (mode[0] == MODE_LAN) {
                s.host = host.getText().toString().trim();
                try { s.port = Integer.parseInt(port.getText().toString().trim()); } catch (NumberFormatException ignored) { }
                s.serial = serial.getText().toString().trim();
                s.accessCode = accessCode.getText().toString().trim();
                RemoteProviderRegistry.saveSettings(p.id(), s);
            } else {
                if (!BambuCloudProvider.isSignedIn()) {
                    state.setText("Sign in to your Bambu account first");
                    return;
                }
                s.serial = profile.serial;
            }
            active = p;
            p.connect(ctx, profile, s, listener);
        });
        actions.addView(connect, weight());

        Button disconnect = button(ctx, "Disconnect");
        disconnect.setOnClickListener(v -> {
            if (active != null) active.disconnect();
            else if (lan != null) lan.disconnect();
        });
        actions.addView(disconnect, weight());

        for (RemoteProvider.Command cmd : new RemoteProvider.Command[]{
                RemoteProvider.Command.PAUSE, RemoteProvider.Command.RESUME, RemoteProvider.Command.STOP}) {
            Button b = button(ctx, label(cmd));
            b.setOnClickListener(v -> dispatch(cmd, listener));
            card.addView(b, fullWidth());
        }

        Button nozzle = button(ctx, "Set nozzle temperature");
        nozzle.setOnClickListener(v -> promptNumber(ctx, "Nozzle target (°C)", value -> setTemperature(value, -1, listener)));
        card.addView(nozzle, fullWidth());

        Button bed = button(ctx, "Set bed temperature");
        bed.setOnClickListener(v -> promptNumber(ctx, "Bed target (°C)", value -> setTemperature(-1, value, listener)));
        card.addView(bed, fullWidth());

        Button filament = button(ctx, "Set filament preset (AMS slot 1)");
        filament.setOnClickListener(v -> promptFilament(ctx, listener));
        card.addView(filament, fullWidth());

        return card;
    }

    private void dispatch(RemoteProvider.Command cmd, RemoteProvider.Listener listener) {
        if (active == null) {
            listener.onStateChanged(RemoteProvider.State.ERROR, "Connect first");
            return;
        }
        active.sendCommand(cmd, listener);
    }

    private void setTemperature(int nozzle, int bed, RemoteProvider.Listener listener) {
        if (active instanceof BambuCloudProvider)
            ((BambuCloudProvider) active).setTemperature(nozzle, bed, listener);
        else if (active instanceof BambuLanProvider)
            ((BambuLanProvider) active).setTemperature(nozzle, bed, listener);
        else
            listener.onStateChanged(RemoteProvider.State.ERROR, "Temperature control is not available");
    }

    // ------------------------------------------------------------------ other vendors

    private View buildGenericCard(Context ctx, RemoteProvider provider, RemotePrinterProfile profile) {
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        LinearLayout card = card(ctx);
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
        EditText host = field(ctx, card, "Host / IP", saved.host);
        EditText port = field(ctx, card, "Port", String.valueOf(saved.port));
        EditText serial = field(ctx, card, "Serial", saved.serial);
        EditText accessCode = field(ctx, card, "Access code", saved.accessCode);
        if (!profile.serial.isEmpty() && serial.getText().length() == 0) serial.setText(profile.serial);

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
            s.host = host.getText().toString().trim();
            try { s.port = Integer.parseInt(port.getText().toString().trim()); } catch (NumberFormatException ignored) { }
            s.serial = serial.getText().toString().trim();
            s.accessCode = accessCode.getText().toString().trim();
            RemoteProviderRegistry.saveSettings(provider.id(), s);
            active = provider;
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
        return card;
    }

    // ------------------------------------------------------------------ dialogs

    /** Themed title: the dialog builder's own title colour is dim on the dark surface. */
    private static void addTitle(Context ctx, LinearLayout box, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(20);
        t.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        t.setPadding(0, 0, 0, ViewUtils.dp(6));
        box.addView(t, 0);
    }

    /** Dialogs must not vanish on an accidental outside tap or Back; Cancel is the way out. */
    private static AlertDialog locked(androidx.appcompat.app.AlertDialog.Builder b) {
        AlertDialog d = b.create();
        d.setCanceledOnTouchOutside(false);
        d.setCancelable(false);
        return d;
    }

    private void promptSignIn(Context ctx, Runnable onSignedIn) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ViewUtils.dp(20);
        box.setPadding(pad, ViewUtils.dp(8), pad, 0);
        addTitle(ctx, box, "Sign in to Bambu");

        EditText email = new EditText(ctx);
        email.setHint("Bambu account e-mail");
        email.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        email.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        box.addView(email);

        EditText password = new EditText(ctx);
        password.setHint("Password");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        password.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        box.addView(password);

        AlertDialog dlg = locked(new BeamAlertDialogBuilder(ctx)
                .setView(box)
                .setPositiveButton("Continue", null)
                .setNegativeButton(android.R.string.cancel, null));
        dlg.setOnShowListener(d -> {
            Button positive = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setEnabled(false);
            TextWatcher watcher = new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) {
                    positive.setEnabled(email.getText().length() > 0 && password.getText().length() > 0);
                }
            };
            email.addTextChangedListener(watcher);
            password.addTextChangedListener(watcher);
            positive.setOnClickListener(v -> {
                String mail = email.getText().toString().trim();
                String pass = password.getText().toString();
                if (mail.isEmpty() || pass.isEmpty()) return;
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                runAsync(() -> BambuCloudProvider.signIn(mail, pass, false), err -> {
                    if (err == null) {
                        Toast.makeText(ctx, "Signed in", Toast.LENGTH_SHORT).show();
                        dlg.dismiss();
                        onSignedIn.run();
                    } else if (BambuCloudProvider.CODE_REQUIRED.equals(err)) {
                        dlg.dismiss();
                        promptCode(ctx, mail, onSignedIn);
                    } else {
                        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        showError(ctx, "Sign-in failed", err);
                    }
                });
            });
        });
        dlg.show();
    }

    private void promptCode(Context ctx, String mail, Runnable onSignedIn) {
        LinearLayout box = new LinearLayout(ctx);
        box.setPadding(ViewUtils.dp(20), ViewUtils.dp(8), ViewUtils.dp(20), 0);
        addTitle(ctx, box, "Enter the login code");

        EditText code = new EditText(ctx);
        code.setHint("Code from the e-mail");
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        code.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        box.addView(code);

        AlertDialog dlg = locked(new BeamAlertDialogBuilder(ctx)
                .setView(box)
                .setPositiveButton("Sign in", null)
                .setNegativeButton(android.R.string.cancel, null));
        dlg.setOnShowListener(d -> {
            Button positive = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setEnabled(false);
            code.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) {
                    positive.setEnabled(code.getText().length() > 0);
                }
            });
            positive.setOnClickListener(v -> {
                String value = code.getText().toString().trim();
                if (value.isEmpty()) return;
                positive.setEnabled(false);
                runAsync(() -> BambuCloudProvider.signIn(mail, value, true), err -> {
                    if (err == null) {
                        Toast.makeText(ctx, "Signed in", Toast.LENGTH_SHORT).show();
                        dlg.dismiss();
                        onSignedIn.run();
                    } else {
                        positive.setEnabled(true);
                        showError(ctx, "Sign-in failed", err);
                    }
                });
            });
        });
        dlg.show();
    }

    private void promptNumber(Context ctx, String title, java.util.function.IntConsumer onValue) {
        EditText input = new EditText(ctx);
        input.setHint("e.g. 220");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        input.setHintTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
        LinearLayout box = new LinearLayout(ctx);
        box.setPadding(ViewUtils.dp(20), ViewUtils.dp(8), ViewUtils.dp(20), 0);
        box.addView(input);

        locked(new BeamAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("Apply", (d, w) -> {
                    try {
                        onValue.accept(Integer.parseInt(input.getText().toString().trim()));
                    } catch (NumberFormatException e) {
                        Toast.makeText(ctx, "Enter a number", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)).show();
    }

    private void promptFilament(Context ctx, RemoteProvider.Listener listener) {
        final String[] names = {"PLA Basic", "PETG Basic", "ABS", "TPU"};
        final String[] idx = {"GFA00", "GFG00", "GFB00", "GFU00"};
        final String[] types = {"PLA", "PETG", "ABS", "TPU"};
        final int[] tmin = {190, 220, 240, 200};
        final int[] tmax = {230, 260, 270, 240};

        locked(new BeamAlertDialogBuilder(ctx)
                .setTitle("Filament preset")
                .setItems(names, (d, which) -> {
                    if (active instanceof BambuCloudProvider)
                        ((BambuCloudProvider) active).setFilamentPreset(0, 0, idx[which], types[which],
                                "FFFFFFFF", tmin[which], tmax[which], listener);
                    else if (active instanceof BambuLanProvider)
                        ((BambuLanProvider) active).setFilamentPreset(0, 0, idx[which], types[which],
                                "FFFFFFFF", tmin[which], tmax[which], listener);
                    else
                        listener.onStateChanged(RemoteProvider.State.ERROR, "Filament presets are not available");
                })
                .setNegativeButton(android.R.string.cancel, null)).show();
    }

    // ------------------------------------------------------------------ plumbing

    private static LinearLayout card(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        int inner = ViewUtils.dp(14);
        card.setPadding(inner, inner, inner, inner);
        card.setBackgroundResource(R.drawable.bottom_sheet_rounded_background);
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ThemesRepo.getColor(R.attr.dialogBackground)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ViewUtils.dp(12);
        card.setLayoutParams(lp);
        return card;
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

    private interface AsyncResult {
        void onDone(String error);
    }

    private static void runAsync(java.util.concurrent.Callable<String> work, AsyncResult done) {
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
        locked(new BeamAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)).show();
    }
}
