package ru.ytkab0bp.slicebeam.fragment;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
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
 * Laid out as collapsible sections (Connection, Temperature, Filament, Controls) with icons and
 * sliders instead of the desktop plugin's tab strip: on a phone the sections collapse so the whole
 * control surface fits one screen.
 *
 * Every colour comes from {@link ThemesRepo} and the whole view is rebuilt on a theme change: the
 * activity theme stays Material3.Light while the app paints its own palette, so views holding
 * colours captured at creation would show white text on a white surface after switching themes.
 */
public class RemoteFragment extends Fragment {
    private static final int MODE_LAN = 0;
    private static final int MODE_CLOUD = 1;

    private Context ctx;
    private LinearLayout root;
    private RemoteProvider active;
    private String boundProfileKey;
    private ImageButton pauseToggle;
    private ImageButton lightToggle;
    private boolean isPaused;
    private boolean lightIsOn;
    private int mode = MODE_LAN;
    private boolean modeResolved;

    @Override
    public View onCreateView(Context ctx) {
        this.ctx = ctx;
        ScrollView scroll = new ScrollView(ctx);
        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = ViewUtils.dp(16);
        root.setPadding(pad, pad, pad, ViewUtils.dp(32));
        scroll.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        populate();
        return scroll;
    }

    @Override
    public void onResume() {
        super.onResume();
        // The printer preset can change in another tab; rebuild so the backends follow it.
        RemotePrinterProfile profile = RemotePrinterProfile.loadCurrent(ctx);
        if (root != null && !profileKey(profile).equals(boundProfileKey)) {
            root.removeAllViews();
            populate();
        }
    }

    @Override
    public void onApplyTheme() {
        super.onApplyTheme();
        if (root != null && ctx != null) {
            root.removeAllViews();
            populate();
        }
    }

    // ------------------------------------------------------------------ screen assembly

    private void populate() {
        if (root == null || ctx == null) return;
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        RemotePrinterProfile profile = RemotePrinterProfile.loadCurrent(ctx);

        TextView printer = new TextView(ctx);
        printer.setText("Printer: " + profile);
        printer.setTextSize(16);
        printer.setTextColor(textPrimary);
        printer.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
        root.addView(printer);

        TextView subtitle = new TextView(ctx);
        subtitle.setText("Remote control");
        subtitle.setTextSize(12);
        subtitle.setTextColor(textSecondary);
        subtitle.setPadding(0, ViewUtils.dp(2), 0, ViewUtils.dp(14));
        root.addView(subtitle);

        boundProfileKey = profileKey(profile);
        List<RemoteProvider> providers = RemoteProviderRegistry.forProfile(profile);
        if (providers.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText(profile.isEmpty()
                    ? "Select a printer profile in the Printer tab to see remote options."
                    : "No remote backend is implemented yet for this printer.");
            empty.setTextColor(textSecondary);
            empty.setPadding(0, ViewUtils.dp(24), 0, 0);
            root.addView(empty);
            return;
        }

        RemoteProvider lan = null, cloud = null;
        List<RemoteProvider> others = new ArrayList<>();
        for (RemoteProvider p : providers) {
            if (p instanceof BambuLanProvider) lan = p;
            else if (p instanceof BambuCloudProvider) cloud = p;
            else others.add(p);
        }
        if (lan != null || cloud != null) buildBambu(lan, cloud, profile);
        for (RemoteProvider p : others) buildGeneric(p, profile);
    }

    private void buildBambu(RemoteProvider lan, RemoteProvider cloud, RemotePrinterProfile profile) {
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        pauseToggle = null;
        lightToggle = null;
        isPaused = false;
        lightIsOn = false;

        LinearLayout card = card();
        if (!modeResolved) {
            mode = lan != null ? MODE_LAN : MODE_CLOUD;
            modeResolved = true;
        }

        // ---- Connection ----
        LinearLayout connectionBody = section(card, R.drawable.wifi_outline_28, "Connection", true);

        // Bambu account first: it is needed for the cloud transport and stays visible in LAN mode,
        // where it used to be hidden behind the transport switch.
        TextView account = new TextView(ctx);
        account.setTextSize(13);
        account.setTextColor(textSecondary);
        account.setPadding(0, ViewUtils.dp(2), 0, ViewUtils.dp(4));
        Runnable refreshAccount = () -> account.setText(accountLine());
        refreshAccount.run();
        connectionBody.addView(account);

        LinearLayout authRow = new LinearLayout(ctx);
        authRow.setOrientation(LinearLayout.HORIZONTAL);
        Button signIn = button("Sign in to Bambu");
        signIn.setOnClickListener(v -> promptSignIn(refreshAccount));
        authRow.addView(signIn, weight());
        Button signOut = button("Sign out");
        signOut.setOnClickListener(v -> {
            BambuCloudProvider.signOut();
            refreshAccount.run();
            Toast.makeText(ctx, "Signed out", Toast.LENGTH_SHORT).show();
        });
        authRow.addView(signOut, weight());
        connectionBody.addView(authRow);

        TextView modeRow = new TextView(ctx);
        modeRow.setTextSize(14);
        modeRow.setTextColor(textPrimary);
        modeRow.setPadding(0, ViewUtils.dp(2), 0, ViewUtils.dp(8));
        Runnable refreshMode = () -> modeRow.setText("Transport: "
                + (mode == MODE_LAN ? "LAN (access code)" : "Bambu Cloud (account)") + "   \u25be");
        refreshMode.run();
        modeRow.setOnClickListener(v -> {
            if (lan == null || cloud == null) return;
            new BeamAlertDialogBuilder(ctx)
                    .setTitle("Transport")
                    .setItems(new String[]{"LAN (access code)", "Bambu Cloud (account)"}, (d, which) -> {
                        mode = which;
                        refreshMode.run();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        connectionBody.addView(modeRow);

        LinearLayout lanBox = new LinearLayout(ctx);
        lanBox.setOrientation(LinearLayout.VERTICAL);
        RemoteProvider.RemoteConnectionSettings saved = RemoteProviderRegistry.loadSettings("bambu-lan");
        EditText host = field(lanBox, R.drawable.printer_outline_28, "Host / IP", saved.host);
        EditText port = field(lanBox, R.drawable.settings_outline_28, "Port", String.valueOf(saved.port));
        EditText serial = field(lanBox, R.drawable.slot_filament_28, "Serial", saved.serial);
        EditText accessCode = field(lanBox, R.drawable.wrench_outline_28, "Access code", saved.accessCode);
        if (!profile.serial.isEmpty() && serial.getText().length() == 0) serial.setText(profile.serial);
        if (!profile.host.isEmpty() && host.getText().length() == 0) host.setText(profile.host);
        connectionBody.addView(lanBox);

        LinearLayout cloudBox = new LinearLayout(ctx);
        cloudBox.setOrientation(LinearLayout.VERTICAL);
        TextView noCamera = new TextView(ctx);
        noCamera.setText("Cloud control goes through the account broker. No camera feed: the TUTK tunnel is not implemented.");
        noCamera.setTextSize(11);
        noCamera.setTextColor(textSecondary);
        cloudBox.addView(noCamera);
        connectionBody.addView(cloudBox);

        lanBox.setVisibility(mode == MODE_LAN ? View.VISIBLE : View.GONE);
        cloudBox.setVisibility(mode == MODE_CLOUD ? View.VISIBLE : View.GONE);

        TextView state = new TextView(ctx);
        state.setText("Disconnected");
        state.setTextSize(12);
        state.setTextColor(textSecondary);
        state.setPadding(0, ViewUtils.dp(8), 0, ViewUtils.dp(4));
        connectionBody.addView(state);

        RemoteProvider.Listener listener = new RemoteProvider.Listener() {
            @Override public void onStateChanged(RemoteProvider.State s, String detail) {
                ViewUtils.postOnMainThread(() -> state.setText(detail == null ? s.name() : detail));
            }

            @Override public void onStatus(RemoteProvider.Status st) {
                ViewUtils.postOnMainThread(() -> {
                    state.setText(formatStatus(st));
                    isPaused = st.isPaused();
                    lightIsOn = st.lightOn;
                    refreshToggleIcons();
                });
            }
        };

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        connectionBody.addView(actions);
        Button connect = button("Connect");
        connect.setOnClickListener(v -> {
            RemoteProvider p = mode == MODE_LAN ? lan : cloud;
            if (p == null) {
                state.setText("This transport is not available");
                return;
            }
            RemoteProvider.RemoteConnectionSettings s = new RemoteProvider.RemoteConnectionSettings();
            if (mode == MODE_LAN) {
                s.host = host.getText().toString().trim();
                try { s.port = Integer.parseInt(port.getText().toString().trim()); } catch (NumberFormatException ignored) { }
                s.serial = serial.getText().toString().trim();
                s.accessCode = accessCode.getText().toString().trim();
                RemoteProviderRegistry.saveSettings(p.id(), s);
            } else {
                if (!BambuCloudProvider.isSignedIn() && !BambuCloudProvider.hasSavedCredentials()) {
                    state.setText("Sign in to your Bambu account first");
                    return;
                }
                s.serial = profile.serial;
            }
            active = p;
            p.connect(ctx, profile, s, listener);
        });
        actions.addView(connect, weight());
        Button disconnect = button("Disconnect");
        disconnect.setOnClickListener(v -> {
            if (active != null) active.disconnect();
            else if (lan != null) lan.disconnect();
        });
        actions.addView(disconnect, weight());

        // ---- Temperature ----
        LinearLayout tempBody = section(card, R.drawable.ic_thermometer_24, "Temperature", true);
        addSlider(tempBody, "Nozzle", 0, 300, 220, value -> setTemperature(value, -1, listener));
        addSlider(tempBody, "Bed", 0, 120, 60, value -> setTemperature(-1, value, listener));

        // ---- Filament ----
        LinearLayout filBody = section(card, R.drawable.slot_filament_28, "Filament preset (AMS slot 1)", false);
        LinearLayout filRow = new LinearLayout(ctx);
        filRow.setOrientation(LinearLayout.HORIZONTAL);
        for (String n : new String[]{"PLA", "PETG", "ABS", "TPU"}) {
            Button b = button(n);
            b.setOnClickListener(v -> applyFilament(n, listener));
            LinearLayout.LayoutParams lp = weight();
            lp.rightMargin = ViewUtils.dp(6);
            filRow.addView(b, lp);
        }
        filBody.addView(filRow);

        // ---- Controls ----
        LinearLayout ctlBody = section(card, R.drawable.wrench_outline_28, "Controls", true);
        GridLayout grid = new GridLayout(ctx);
        grid.setColumnCount(2);
        grid.setPadding(0, ViewUtils.dp(2), 0, ViewUtils.dp(2));

        pauseToggle = iconButton(R.drawable.ic_pause_24, "Pause or resume the print");
        pauseToggle.setOnClickListener(v -> {
            if (isPaused) {
                dispatch(RemoteProvider.Command.RESUME, listener);
            } else {
                confirmPause(listener);
            }
        });
        grid.addView(pauseToggle, gridCell());

        lightToggle = iconButton(R.drawable.ic_light_off_24, "Toggle the chamber light");
        lightToggle.setOnClickListener(v -> dispatch(
                lightIsOn ? RemoteProvider.Command.LIGHT_OFF : RemoteProvider.Command.LIGHT_ON, listener));
        grid.addView(lightToggle, gridCell());

        ImageButton stop = iconButton(R.drawable.ic_stop_24, "Stop the print");
        stop.setOnClickListener(v -> confirmStop(listener));
        grid.addView(stop, gridCell());

        ctlBody.addView(grid);

        // ---- Fans: part cooling, aux and chamber, as the printer firmware numbers them ----
        LinearLayout fanBody = section(card, R.drawable.ic_fan_24, "Fans", false);
        addSlider(fanBody, "Part cooling", 0, 100, 100, value -> setFan(0, value, listener));
        addSlider(fanBody, "Aux fan", 0, 100, 0, value -> setFan(1, value, listener));
        addSlider(fanBody, "Chamber fan", 0, 100, 0, value -> setFan(2, value, listener));

        root.addView(card);
    }

    private void buildGeneric(RemoteProvider provider, RemotePrinterProfile profile) {
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        LinearLayout card = card();
        LinearLayout body = section(card, R.drawable.printer_outline_28, provider.displayName(), true);
        if (!provider.isImplemented()) {
            TextView reason = new TextView(ctx);
            reason.setText(provider.unavailableReason());
            reason.setTextSize(12);
            reason.setTextColor(textSecondary);
            body.addView(reason);
            root.addView(card);
            return;
        }

        RemoteProvider.RemoteConnectionSettings saved = RemoteProviderRegistry.loadSettings(provider.id());
        EditText host = field(body, R.drawable.printer_outline_28, "Host / IP", saved.host);
        EditText port = field(body, R.drawable.settings_outline_28, "Port", String.valueOf(saved.port));
        EditText serial = field(body, R.drawable.slot_filament_28, "Serial", saved.serial);
        EditText accessCode = field(body, R.drawable.wrench_outline_28, "Access code", saved.accessCode);
        if (!profile.serial.isEmpty() && serial.getText().length() == 0) serial.setText(profile.serial);

        TextView state = new TextView(ctx);
        state.setText("Disconnected");
        state.setTextSize(12);
        state.setTextColor(textSecondary);
        state.setPadding(0, ViewUtils.dp(8), 0, 0);
        body.addView(state);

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
        Button connect = button("Connect");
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
        Button disconnect = button("Disconnect");
        disconnect.setOnClickListener(v -> provider.disconnect());
        actions.addView(disconnect, weight());
        body.addView(actions);

        root.addView(card);
    }

    // ------------------------------------------------------------------ controls

    private ImageButton iconButton(int iconRes, String description) {
        ImageButton b = new ImageButton(ctx);
        b.setImageResource(iconRes);
        b.setContentDescription(description);
        b.setBackground(ViewUtils.createRipple(ThemesRepo.getColor(android.R.attr.colorControlHighlight), 16));
        b.setColorFilter(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        b.setPadding(ViewUtils.dp(14), ViewUtils.dp(14), ViewUtils.dp(14), ViewUtils.dp(14));
        return b;
    }

    private GridLayout.LayoutParams gridCell() {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        lp.setMargins(0, ViewUtils.dp(2), ViewUtils.dp(4), ViewUtils.dp(2));
        return lp;
    }

    /** Pausing needs a confirmation: it interrupts a running print. */
    private void confirmPause(RemoteProvider.Listener listener) {
        locked(new BeamAlertDialogBuilder(ctx)
                .setTitle("Pause print?")
                .setMessage("The printer will pause the running job.")
                .setPositiveButton("Pause", (d, w) -> dispatch(RemoteProvider.Command.PAUSE, listener))
                .setNegativeButton(android.R.string.cancel, null)).show();
    }

    private void confirmStop(RemoteProvider.Listener listener) {
        locked(new BeamAlertDialogBuilder(ctx)
                .setTitle("Stop print?")
                .setMessage("The current job will be cancelled.")
                .setPositiveButton("Stop", (d, w) -> dispatch(RemoteProvider.Command.STOP, listener))
                .setNegativeButton(android.R.string.cancel, null)).show();
    }

    private void refreshToggleIcons() {
        if (pauseToggle != null) {
            pauseToggle.setImageResource(isPaused ? R.drawable.ic_play_24 : R.drawable.ic_pause_24);
            pauseToggle.setContentDescription(isPaused ? "Resume the print" : "Pause the print");
        }
        if (lightToggle != null) {
            lightToggle.setImageResource(lightIsOn ? R.drawable.ic_light_on_24 : R.drawable.ic_light_off_24);
            lightToggle.setContentDescription(lightIsOn ? "Turn the chamber light off" : "Turn the chamber light on");
        }
    }

    private void dispatch(RemoteProvider.Command cmd, RemoteProvider.Listener listener) {
        if (active == null) {
            listener.onStateChanged(RemoteProvider.State.ERROR, "Connect first");
            return;
        }
        active.sendCommand(cmd, listener);
    }

    private void setFan(int index, int percent, RemoteProvider.Listener listener) {
        if (active instanceof BambuCloudProvider)
            ((BambuCloudProvider) active).setFanSpeed(index, percent, listener);
        else if (active instanceof BambuLanProvider)
            ((BambuLanProvider) active).setFanSpeed(index, percent, listener);
        else
            listener.onStateChanged(RemoteProvider.State.ERROR, "Fan control is not available");
    }

    private void setTemperature(int nozzle, int bed, RemoteProvider.Listener listener) {
        if (active instanceof BambuCloudProvider)
            ((BambuCloudProvider) active).setTemperature(nozzle, bed, listener);
        else if (active instanceof BambuLanProvider)
            ((BambuLanProvider) active).setTemperature(nozzle, bed, listener);
        else
            listener.onStateChanged(RemoteProvider.State.ERROR, "Temperature control is not available");
    }

    private void applyFilament(String name, RemoteProvider.Listener listener) {
        String idx, type;
        int tmin, tmax;
        switch (name) {
            case "PETG": idx = "GFG00"; type = "PETG"; tmin = 220; tmax = 260; break;
            case "ABS": idx = "GFB00"; type = "ABS"; tmin = 240; tmax = 270; break;
            case "TPU": idx = "GFU00"; type = "TPU"; tmin = 200; tmax = 240; break;
            default: idx = "GFA00"; type = "PLA"; tmin = 190; tmax = 230; break;
        }
        if (active instanceof BambuCloudProvider)
            ((BambuCloudProvider) active).setFilamentPreset(0, 0, idx, type, "FFFFFFFF", tmin, tmax, listener);
        else if (active instanceof BambuLanProvider)
            ((BambuLanProvider) active).setFilamentPreset(0, 0, idx, type, "FFFFFFFF", tmin, tmax, listener);
        else
            listener.onStateChanged(RemoteProvider.State.ERROR, "Filament presets are not available");
    }

    private static String profileKey(RemotePrinterProfile p) {
        return p.vendor + "|" + p.model + "|" + p.preset;
    }

    private String accountLine() {
        if (BambuCloudProvider.isSignedIn()) return "Signed in as " + BambuCloudProvider.signedInAccount();
        if (BambuCloudProvider.hasSavedCredentials()) return "Saved account: " + BambuCloudProvider.signedInAccount();
        return "Not signed in";
    }

    // ------------------------------------------------------------------ widgets

    /** Collapsible section: header with icon, title and chevron; returns its body container. */
    private LinearLayout section(LinearLayout parent, int iconRes, String title, boolean expanded) {
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, ViewUtils.dp(10), 0, ViewUtils.dp(6));

        ImageView icon = new ImageView(ctx);
        icon.setImageResource(iconRes);
        icon.setColorFilter(textPrimary, PorterDuff.Mode.SRC_IN);
        header.addView(icon, new LinearLayout.LayoutParams(ViewUtils.dp(22), ViewUtils.dp(22)));

        TextView label = new TextView(ctx);
        label.setText(title);
        label.setTextSize(15);
        label.setTextColor(textPrimary);
        label.setTypeface(ViewUtils.getTypeface(ViewUtils.ROBOTO_MEDIUM));
        label.setPadding(ViewUtils.dp(10), 0, 0, 0);
        header.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chevron = new TextView(ctx);
        chevron.setText(expanded ? "\u25b4" : "\u25be");
        chevron.setTextSize(14);
        chevron.setTextColor(textSecondary);
        header.addView(chevron);

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ViewUtils.dp(32), 0, 0, ViewUtils.dp(6));
        body.setVisibility(expanded ? View.VISIBLE : View.GONE);

        header.setOnClickListener(v -> {
            boolean show = body.getVisibility() != View.VISIBLE;
            body.setVisibility(show ? View.VISIBLE : View.GONE);
            chevron.setText(show ? "\u25b4" : "\u25be");
        });

        parent.addView(header);
        parent.addView(body);
        return body;
    }

    private EditText field(LinearLayout parent, int iconRes, String hint, String value) {
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ViewUtils.dp(4), 0, 0);

        ImageView icon = new ImageView(ctx);
        icon.setImageResource(iconRes);
        icon.setColorFilter(textSecondary, PorterDuff.Mode.SRC_IN);
        row.addView(icon, new LinearLayout.LayoutParams(ViewUtils.dp(18), ViewUtils.dp(18)));

        EditText e = new EditText(ctx);
        e.setHint(hint);
        e.setText(value);
        e.setTextSize(14);
        e.setSingleLine(true);
        e.setTextColor(textPrimary);
        e.setHintTextColor(textSecondary);
        e.setBackgroundTintList(ColorStateList.valueOf(textSecondary));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = ViewUtils.dp(10);
        row.addView(e, lp);

        parent.addView(row);
        return e;
    }

    private void addSlider(LinearLayout parent, String label, int min, int max, int initial,
                           java.util.function.IntConsumer onApply) {
        int textPrimary = ThemesRepo.getColor(android.R.attr.textColorPrimary);
        int textSecondary = ThemesRepo.getColor(android.R.attr.textColorSecondary);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, ViewUtils.dp(6), 0, 0);

        TextView name = new TextView(ctx);
        name.setText(label);
        name.setTextSize(13);
        name.setTextColor(textPrimary);
        header.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView value = new TextView(ctx);
        value.setText(String.valueOf(initial));
        value.setTextSize(13);
        value.setTextColor(textSecondary);
        header.addView(value);
        parent.addView(header);

        SeekBar bar = new SeekBar(ctx);
        bar.setMax(max - min);
        bar.setProgress(initial - min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                value.setText(String.valueOf(progress + min));
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                onApply.accept(seekBar.getProgress() + min);
            }
        });
        parent.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ------------------------------------------------------------------ dialogs

    private AlertDialog locked(androidx.appcompat.app.AlertDialog.Builder b) {
        AlertDialog d = b.create();
        d.setCanceledOnTouchOutside(false);
        d.setCancelable(false);
        return d;
    }

    private void promptSignIn(Runnable onSignedIn) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ViewUtils.dp(20);
        box.setPadding(pad, ViewUtils.dp(8), pad, 0);
        addTitle(box, "Sign in to Bambu");

        EditText email = new EditText(ctx);
        email.setHint("Bambu account e-mail");
        email.setText(BambuCloudProvider.signedInAccount());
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
                positive.setEnabled(false);
                runAsync(() -> BambuCloudProvider.signIn(mail, pass, false), err -> {
                    if (err == null) {
                        Toast.makeText(ctx, "Signed in", Toast.LENGTH_SHORT).show();
                        dlg.dismiss();
                        onSignedIn.run();
                    } else if (BambuCloudProvider.CODE_REQUIRED.equals(err)) {
                        dlg.dismiss();
                        promptCode(mail, onSignedIn);
                    } else {
                        positive.setEnabled(true);
                        showError("Sign-in failed", err);
                    }
                });
            });
        });
        dlg.show();
    }

    private void promptCode(String mail, Runnable onSignedIn) {
        LinearLayout box = new LinearLayout(ctx);
        box.setPadding(ViewUtils.dp(20), ViewUtils.dp(8), ViewUtils.dp(20), 0);
        addTitle(box, "Enter the login code");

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
                        showError("Sign-in failed", err);
                    }
                });
            });
        });
        dlg.show();
    }

    private void addTitle(LinearLayout box, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(20);
        t.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
        t.setPadding(0, 0, 0, ViewUtils.dp(6));
        box.addView(t, 0);
    }

    private interface AsyncResult {
        void onDone(String error);
    }

    private void runAsync(java.util.concurrent.Callable<String> work, AsyncResult done) {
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

    private void showError(String title, String message) {
        locked(new BeamAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)).show();
    }

    // ------------------------------------------------------------------ plumbing

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        int inner = ViewUtils.dp(14);
        card.setPadding(inner, inner, inner, inner);
        card.setBackground(ViewUtils.createCardBackground(ctx));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ViewUtils.dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    /** Plain text button: actions carry no icons, only the section headers do. */
    private Button button(String text) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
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
}
