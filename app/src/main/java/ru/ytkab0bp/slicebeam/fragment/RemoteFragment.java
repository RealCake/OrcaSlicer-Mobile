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
            reason.setTextColor(ThemesRepo.getColor(android.R.attr.textColorSecondary));
            reason.setPadding(0, ViewUtils.dp(6), 0, 0);
            card.addView(reason);
            return card;
        }

        RemoteProvider.RemoteConnectionSettings saved = RemoteProviderRegistry.loadSettings(provider.id());

        EditText host = field(ctx, card, "Host / IP", saved.host);
        EditText port = field(ctx, card, "Port", String.valueOf(saved.port));
        EditText serial = field(ctx, card, "Serial", saved.serial);
        EditText code = field(ctx, card, "Access code", saved.accessCode);

        if (profile.serial != null && !profile.serial.isEmpty() && serial.getText().length() == 0)
            serial.setText(profile.serial);
        if (profile.host != null && !profile.host.isEmpty() && host.getText().length() == 0)
            host.setText(profile.host);

        TextView state = new TextView(ctx);
        state.setText("Disconnected");
        state.setTextSize(12);
        state.setTextColor(ThemesRepo.getColor(android.R.attr.textColorPrimary));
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
            s.accessCode = code.getText().toString().trim();
            RemoteProviderRegistry.saveSettings(provider.id(), s);
            active[0] = provider;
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
