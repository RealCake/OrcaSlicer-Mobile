package ru.ytkab0bp.slicebeam.remote;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import ru.ytkab0bp.slicebeam.utils.Prefs;

/**
 * Bambu cloud backend: MQTT over TLS to the regional broker, authenticated with the account token.
 *
 * This is the path the official bambu_networking plugin uses when the printer is bound to a Bambu
 * account (cloud mode) instead of the local access-code link. Sign-in is done through
 * {@link BambuCloudApi}; the token and uid are kept in preferences so the user signs in once.
 *
 * Camera streaming is deliberately not part of this provider: it needs the TUTK/IOTC tunnel, which
 * is a separate transport, and the Remote tab must not advertise a feed the app cannot deliver.
 */
public final class BambuCloudProvider implements RemoteProvider {
    private static final String TAG = "BambuCloud";
    private static final String K_TOKEN = "bambu_cloud_token";
    private static final String K_UID = "bambu_cloud_uid";
    private static final String K_ACCOUNT = "bambu_cloud_account";
    private static final String K_REGION = "bambu_cloud_region";
    private static final String K_PASSWORD = "bambu_cloud_password";

    private MqttLiteClient client;
    private volatile State state = State.DISCONNECTED;
    private volatile Status status;
    private volatile Listener listener;
    private volatile String serial = "";
    private int sequence = 1;
    private Context lastCtx;
    private RemotePrinterProfile lastProfile;
    private RemoteConnectionSettings lastSettings;
    /** Kept between the password step and the code step of a 2FA login. */
    private static String pendingTfaKey = "";

    @Override public String id() { return "bambu-cloud"; }

    @Override public String displayName() { return "Bambu Cloud (account)"; }

    @Override public boolean supports(RemotePrinterProfile profile) { return profile.isBambu(); }

    @Override public boolean isImplemented() { return true; }

    // ------------------------------------------------------------------ session helpers

    public static boolean isSignedIn() {
        return !Prefs.getPrefs().getString(K_TOKEN, "").isEmpty();
    }

    public static String signedInAccount() {
        return Prefs.getPrefs().getString(K_ACCOUNT, "");
    }

    public static void signOut() {
        Prefs.getPrefs().edit().remove(K_TOKEN).remove(K_UID).remove(K_ACCOUNT).remove(K_PASSWORD).apply();
    }

    /** Forgets the session but keeps the credentials used by auto sign-in. */
    public static void signOutKeepingCredentials() {
        Prefs.getPrefs().edit().remove(K_TOKEN).remove(K_UID).apply();
    }

    private static String b64(String value) {
        return android.util.Base64.encodeToString(value.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                android.util.Base64.NO_WRAP);
    }

    private static String unb64(String value) {
        try {
            return new String(android.util.Base64.decode(value, android.util.Base64.NO_WRAP),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static void rememberCredentials(String account, String password) {
        Prefs.getPrefs().edit()
                .putString(K_ACCOUNT, account)
                .putString(K_PASSWORD, b64(password))
                .apply();
    }

    public static boolean hasSavedCredentials() {
        return !Prefs.getPrefs().getString(K_ACCOUNT, "").isEmpty()
                && !Prefs.getPrefs().getString(K_PASSWORD, "").isEmpty();
    }

    /** Silent sign-in with the remembered credentials; returns null on success. */
    public static String signInSaved() {
        String account = Prefs.getPrefs().getString(K_ACCOUNT, "");
        String password = unb64(Prefs.getPrefs().getString(K_PASSWORD, ""));
        if (account.isEmpty() || password.isEmpty()) return "No saved credentials";
        return signIn(account, password, false);
    }

    /**
     * Blocking sign-in used by the UI on a worker thread.
     *
     * @param code non-null for the mailed-code flow, null to use the password
     * @return null on success, otherwise a human-readable error
     */
    public static final String CODE_REQUIRED = "CODE_REQUIRED";

    public static String signIn(String account, String passwordOrCode, boolean useCode) {
        try {
            BambuCloudApi.Session s = useCode
                    ? BambuCloudApi.loginWithCode(account, passwordOrCode, pendingTfaKey)
                    : BambuCloudApi.loginWithPassword(account, passwordOrCode);
            if (s.needsCode) {
                pendingTfaKey = s.tfaKey;
                return CODE_REQUIRED;   // the account service mailed a code
            }
            BambuCloudApi.fetchUid(s);
            String region = BambuCloudApi.fetchRegion(s);
            if (!region.isEmpty()) Prefs.getPrefs().edit().putString(K_REGION, region).apply();
            pendingTfaKey = "";
            Prefs.getPrefs().edit()
                    .putString(K_TOKEN, s.accessToken)
                    .putString(K_UID, s.uid)
                    .putString(K_ACCOUNT, account)
                    .apply();
            if (!useCode) rememberCredentials(account, passwordOrCode);
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }

    /** Requests a login code by mail; returns null on success. */
    public static String requestCode(String account) {
        try {
            BambuCloudApi.Session s = BambuCloudApi.requestCode(account);
            if (!s.accessToken.isEmpty()) {          // account without 2FA: already logged in
                BambuCloudApi.fetchUid(s);
                Prefs.getPrefs().edit()
                        .putString(K_TOKEN, s.accessToken)
                        .putString(K_UID, s.uid)
                        .putString(K_ACCOUNT, account)
                        .apply();
            }
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }

    /** Prints bound to the account; blocking, for the device picker. */
    public static List<BambuCloudApi.Device> listDevices() throws IOException {
        String token = Prefs.getPrefs().getString(K_TOKEN, "");
        if (token.isEmpty()) throw new IOException("Not signed in");
        BambuCloudApi.Session s = new BambuCloudApi.Session();
        s.accessToken = token;
        return BambuCloudApi.listDevices(s);
    }

    // ------------------------------------------------------------------ provider

    @Override
    public void connect(Context ctx, RemotePrinterProfile profile, RemoteConnectionSettings settings, Listener l) {
        disconnect();
        this.listener = l;
        this.lastCtx = ctx;
        this.lastProfile = profile;
        this.lastSettings = settings;

        final String host = BambuCloudApi.mqttHost(Prefs.getPrefs().getString(K_REGION, "us"));
        final String requestedSerial = settings.serial != null && !settings.serial.isEmpty()
                ? settings.serial.trim() : profile.serial;

        setState(State.CONNECTING, "Connecting via Bambu cloud");
        // Everything below can block (sign-in HTTP, device list, TLS, MQTT): never on the UI thread,
        // which is what raised NetworkOnMainThreadException when the token was missing.
        new Thread(() -> {
            try {
                String token = Prefs.getPrefs().getString(K_TOKEN, "");
                String uid = Prefs.getPrefs().getString(K_UID, "");
                if (token.isEmpty() || uid.isEmpty()) {
                    if (!hasSavedCredentials()) {
                        setState(State.ERROR, "Sign in to your Bambu account first");
                        return;
                    }
                    setState(State.CONNECTING, "Signing in with the saved account");
                    String err = signInSaved();
                    if (err != null) {
                        setState(State.ERROR, err);
                        return;
                    }
                    token = Prefs.getPrefs().getString(K_TOKEN, "");
                    uid = Prefs.getPrefs().getString(K_UID, "");
                }

                String targetSerial = requestedSerial;
                if (targetSerial.isEmpty()) {
                    List<BambuCloudApi.Device> devices = listDevices();
                    if (devices.isEmpty()) {
                        setState(State.ERROR, "No printers are bound to this account");
                        return;
                    }
                    targetSerial = devices.get(0).serial;
                }
                serial = targetSerial;

                // An account may live on any regional broker; the stored region is tried first, then
                // the others, because a broker from the wrong region accepts TLS but rejects the uid.
                java.util.LinkedHashSet<String> hosts = new java.util.LinkedHashSet<>();
                hosts.add(host);
                hosts.add(BambuCloudApi.mqttHost("us"));
                hosts.add(BambuCloudApi.mqttHost("eu"));
                hosts.add(BambuCloudApi.mqttHost("cn"));

                Exception lastError = null;
                int index = 0;
                for (String brokerHost : hosts) {
                    index++;
                    setState(State.CONNECTING, "Connecting to " + brokerHost);
                    MqttLiteClient c = null;
                    try {
                        String clientId = "orca-mobile-" + Integer.toHexString((int) (Math.random() * 0xFFFFFF));
                        c = new MqttLiteClient(brokerHost, 8883, clientId, "u_" + uid, token,
                                new MqttLiteClient.Callback() {
                            @Override public void onMessage(String topic, byte[] payload) {
                                handleReport(new String(payload, StandardCharsets.UTF_8));
                            }
                            @Override public void onClosed(String reason) {
                                if (state != State.DISCONNECTED) setState(State.ERROR, reason);
                            }
                        });
                        c.connect(15_000);
                        c.subscribe("device/" + serial + "/report");
                        client = c;
                        Prefs.getPrefs().edit().putString(K_REGION, brokerHost.startsWith("eu") ? "eu"
                                : brokerHost.startsWith("cn") ? "cn" : "us").apply();
                        setState(State.CONNECTED, "Connected via " + brokerHost);
                        c.publish("device/" + serial + "/request",
                                "{\"pushing\":{\"sequence_id\":\"1\",\"command\":\"pushall\"}}");
                        return;
                    } catch (Exception e) {
                        lastError = e;
                        if (c != null) c.disconnect();
                    }
                }
                if (lastError != null) throw lastError;
            } catch (Exception e) {
                Log.w(TAG, "cloud connect failed", e);
                setState(State.ERROR, e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, "bambu-cloud-connect").start();
    }

    @Override
    public void disconnect() {
        MqttLiteClient c = client;
        client = null;
        if (c != null) c.disconnect();
        setState(State.DISCONNECTED, "Disconnected");
    }

    @Override
    public void sendCommand(Command command, Listener l) {
        String seq = String.valueOf(sequence++);
        switch (command) {
            case PAUSE:  publish("{\"print\":{\"sequence_id\":\"" + seq + "\",\"command\":\"pause\"}}", l); break;
            case RESUME: publish("{\"print\":{\"sequence_id\":\"" + seq + "\",\"command\":\"resume\"}}", l); break;
            case STOP:   publish("{\"print\":{\"sequence_id\":\"" + seq + "\",\"command\":\"stop\"}}", l); break;
            case LIGHT_ON:
            case LIGHT_OFF:
                publish("{\"system\":{\"sequence_id\":\"" + seq + "\",\"command\":\"ledctrl\","
                        + "\"led_node\":\"chamber_light\",\"led_mode\":\""
                        + (command == Command.LIGHT_ON ? "on" : "off") + "\"}}", l);
                break;
            default:
                l.onStateChanged(State.ERROR, "Unsupported command: " + command);
        }
    }

    /** Sets the nozzle/bed target through a G-code line, which every firmware understands. */
    public void setTemperature(int nozzle, int bed, Listener l) {
        StringBuilder g = new StringBuilder();
        if (nozzle > 0) g.append("M104 S").append(nozzle).append('\n');
        if (bed > 0) g.append("M140 S").append(bed).append('\n');
        if (g.length() == 0) {
            l.onStateChanged(State.ERROR, "Enter a nozzle or bed temperature");
            return;
        }
        publish("{\"print\":{\"sequence_id\":\"" + (sequence++) + "\",\"command\":\"gcode_line\","
                + "\"param\":\"" + g.toString().trim().replace("\n", "\\n") + "\"}}", l);
    }

    /**
     * Applies a filament preset to an AMS slot. Bambu firmware matches the preset by tray_info_idx,
     * so the caller passes the preset id (e.g. GFA00 PLA Basic) together with its type and temps.
     */
    public void setFilamentPreset(int amsId, int slotId, String trayInfoIdx, String trayType,
                                  String colorHex, int tempMin, int tempMax, Listener l) {
        try {
            JSONObject p = new JSONObject();
            JSONObject print = new JSONObject();
            print.put("sequence_id", String.valueOf(sequence++));
            print.put("command", "ams_filament_setting");
            print.put("ams_id", amsId);
            print.put("slot_id", slotId);
            print.put("tray_info_idx", trayInfoIdx);
            print.put("tray_type", trayType);
            print.put("tray_color", colorHex);
            print.put("nozzle_temp_min", tempMin);
            print.put("nozzle_temp_max", tempMax);
            p.put("print", print);
            publish(p.toString(), l);
        } catch (Exception e) {
            l.onStateChanged(State.ERROR, e.toString());
        }
    }

    /** Fan speed 0..100 via M106; index 0 = part cooling, 1 = aux, 2 = chamber. */
    public void setFanSpeed(int fanIndex, int percent, Listener l) {
        int value = Math.max(0, Math.min(100, percent)) * 255 / 100;
        publish("{\"print\":{\"sequence_id\":\"" + (sequence++) + "\",\"command\":\"gcode_line\","
                + "\"param\":\"M106 P" + fanIndex + " S" + value + "\"}}", l);
    }

    @Override public Status status() { return status; }

    private void publish(String body, Listener l) {
        // The MQTT write is network I/O and commands come from button taps: keep it off the UI thread.
        new Thread(() -> {
            MqttLiteClient c = client;
            if (c == null || state != State.CONNECTED) {
                l.onStateChanged(State.ERROR, "Not connected");
                return;
            }
            try {
                c.publish("device/" + serial + "/request", body);
            } catch (Exception e) {
                // A dead socket is the usual reason: report what happened and rebuild the session so the
                // next command can go through instead of failing forever.
                l.onStateChanged(State.ERROR, "Publish failed: " + e
                        + " - reconnecting; press the command again");
                try {
                    c.disconnect();
                } catch (Exception ignored) {
                }
                client = null;
                if (lastCtx != null && lastProfile != null && lastSettings != null) {
                    connect(lastCtx, lastProfile, lastSettings, l);
                }
            }
        }, "bambu-publish").start();
    }

    private void setState(State s, String detail) {
        state = s;
        Listener l = listener;
        if (l != null) l.onStateChanged(s, detail);
    }

    private void handleReport(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONObject print = root.optJSONObject("print");
            if (print == null) return;
            Status s = status != null ? status : new Status();
            if (print.has("state")) s.state = print.optString("state", s.state);
            if (print.has("mc_percent")) s.progress = print.optInt("mc_percent", s.progress);
            if (print.has("nozzle_temper")) s.nozzleTemp = print.optDouble("nozzle_temper", s.nozzleTemp);
            if (print.has("nozzle_target_temper")) s.nozzleTarget = print.optDouble("nozzle_target_temper", s.nozzleTarget);
            if (print.has("bed_temper")) s.bedTemp = print.optDouble("bed_temper", s.bedTemp);
            if (print.has("bed_target_temper")) s.bedTarget = print.optDouble("bed_target_temper", s.bedTarget);
            if (print.has("subtask_name")) s.jobName = print.optString("subtask_name", s.jobName);
            if (print.has("mc_remaining_time")) s.remainingMinutes = print.optInt("mc_remaining_time", s.remainingMinutes);
            org.json.JSONArray lights = print.optJSONArray("lights_report");
            if (lights != null) {
                for (int i = 0; i < lights.length(); i++) {
                    JSONObject l = lights.optJSONObject(i);
                    if (l != null && "chamber_light".equals(l.optString("node")))
                        s.lightOn = "on".equals(l.optString("mode"));
                }
            }
            status = s;
            Listener l = listener;
            if (l != null) l.onStatus(s);
        } catch (Exception e) {
            Log.w(TAG, "bad report", e);
        }
    }
}
