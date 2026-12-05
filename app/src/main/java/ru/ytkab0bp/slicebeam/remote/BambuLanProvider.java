package ru.ytkab0bp.slicebeam.remote;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * Bambu Lab LAN backend (MQTT over TLS, port 8883).
 *
 * This is the first half of the open-bamboo-networking port: LAN control works without any cloud
 * account, which is exactly the mode the OBN configuration targets. The cloud/TUTK half lives in
 * {@link BambuCloudProvider} and shares the OBN settings recorded below.
 *
 * OBN configuration this backend assumes (kept in code so both halves agree):
 *   block_cloud            0              -> cloud features are not blocked
 *   cloud_print            cloud_only     -> printing goes through the cloud, LAN is for control
 *   client_name            BambuStudio    -> accepted client identity
 *   prefer_lan_over_tutk   0              -> TUTK unless a LAN link is explicitly preferred
 */
public final class BambuLanProvider implements RemoteProvider {
    private static final String TAG = "BambuLan";

    public static final int LAN_PORT = 8883;
    public static final String LAN_USER = "bblp";

    // OBN settings, verbatim:
    public static final boolean OBN_BLOCK_CLOUD = false;             // block_cloud = 0
    public static final String OBN_CLOUD_PRINT = "cloud_only";       // cloud_print = cloud_only
    public static final String OBN_CLIENT_NAME = "BambuStudio";      // client_name = BambuStudio
    public static final boolean OBN_PREFER_LAN_OVER_TUTK = false;    // prefer_lan_over_tutk = 0

    private MqttLiteClient client;
    private volatile State state = State.DISCONNECTED;
    private volatile Status status;
    private volatile Listener listener;
    private volatile String serial = "";
    private int sequence = 1;
    private Context lastCtx;
    private RemotePrinterProfile lastProfile;
    private RemoteConnectionSettings lastSettings;

    @Override public String id() { return "bambu-lan"; }

    @Override public String displayName() { return "Bambu Lab (LAN)"; }

    @Override public boolean supports(RemotePrinterProfile profile) { return profile.isBambu(); }

    @Override
    public void connect(Context ctx, RemotePrinterProfile profile, RemoteConnectionSettings settings, Listener l) {
        if (!settings.isComplete()) {
            l.onStateChanged(State.ERROR, "Host, serial and access code are required");
            return;
        }
        disconnect();
        this.listener = l;
        this.lastCtx = ctx;
        this.lastProfile = profile;
        this.lastSettings = settings;
        this.serial = settings.serial.trim();
        setState(State.CONNECTING, "Connecting to " + settings.host + ":" + settings.port);

        new Thread(() -> {
            try {
                String clientId = "orca-mobile-" + Integer.toHexString((int) (Math.random() * 0xFFFFFF));
                MqttLiteClient c = new MqttLiteClient(settings.host.trim(), settings.port, clientId,
                        LAN_USER, settings.accessCode.trim(), new MqttLiteClient.Callback() {
                    @Override public void onMessage(String topic, byte[] payload) {
                        handleReport(new String(payload, StandardCharsets.UTF_8));
                    }
                    @Override public void onClosed(String reason) {
                        if (state != State.DISCONNECTED) setState(State.ERROR, reason);
                    }
                });
                c.connect(12_000);
                c.subscribe("device/" + serial + "/report");
                client = c;
                setState(State.CONNECTED, "Connected to " + settings.host);
                // Ask for the full state so the UI is populated before the next periodic report.
                c.publish("device/" + serial + "/request", "{\"pushing\":{\"sequence_id\":\"1\",\"command\":\"pushall\"}}");
            } catch (Exception e) {
                Log.w(TAG, "connect failed", e);
                setState(State.ERROR, e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, "bambu-connect").start();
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
        MqttLiteClient c = client;
        if (c == null || state != State.CONNECTED) {
            l.onStateChanged(State.ERROR, "Not connected");
            return;
        }
        String seq = String.valueOf(sequence++);
        String body;
        switch (command) {
            case PAUSE:  body = "{\"print\":{\"sequence_id\":\"" + seq + "\",\"command\":\"pause\"}}"; break;
            case RESUME: body = "{\"print\":{\"sequence_id\":\"" + seq + "\",\"command\":\"resume\"}}"; break;
            case STOP:   body = "{\"print\":{\"sequence_id\":\"" + seq + "\",\"command\":\"stop\"}}"; break;
            case LIGHT_ON:
            case LIGHT_OFF:
                body = "{\"system\":{\"sequence_id\":\"" + seq + "\",\"command\":\"ledctrl\","
                        + "\"led_node\":\"chamber_light\",\"led_mode\":\""
                        + (command == Command.LIGHT_ON ? "on" : "off") + "\"}}";
                break;
            default:
                l.onStateChanged(State.ERROR, "Unsupported command: " + command);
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
    }

    /** Sets nozzle/bed targets through G-code, which every firmware understands. */
    public void setTemperature(int nozzle, int bed, Listener l) {
        StringBuilder g = new StringBuilder();
        if (nozzle > 0) g.append("M104 S").append(nozzle).append('\n');
        if (bed > 0) g.append("M140 S").append(bed).append('\n');
        if (g.length() == 0) { l.onStateChanged(State.ERROR, "Enter a nozzle or bed temperature"); return; }
        publish("{\"print\":{\"sequence_id\":\"" + (sequence++) + "\",\"command\":\"gcode_line\","
                + "\"param\":\"" + g.toString().trim().replace("\n", "\\n") + "\"}}", l);
    }

    public void setFilamentPreset(int amsId, int slotId, String trayInfoIdx, String trayType,
                                  String colorHex, int tempMin, int tempMax, Listener l) {
        try {
            org.json.JSONObject print = new org.json.JSONObject();
            print.put("sequence_id", String.valueOf(sequence++));
            print.put("command", "ams_filament_setting");
            print.put("ams_id", amsId);
            print.put("slot_id", slotId);
            print.put("tray_info_idx", trayInfoIdx);
            print.put("tray_type", trayType);
            print.put("tray_color", colorHex);
            print.put("nozzle_temp_min", tempMin);
            print.put("nozzle_temp_max", tempMax);
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("print", print);
            publish(root.toString(), l);
        } catch (Exception e) {
            l.onStateChanged(State.ERROR, e.toString());
        }
    }

    private void publish(String body, Listener l) {
        MqttLiteClient c = client;
        if (c == null || state != State.CONNECTED) { l.onStateChanged(State.ERROR, "Not connected"); return; }
        // The MQTT write is network I/O and commands come from button taps: keep it off the UI thread.
        new Thread(() -> {
            try {
                c.publish("device/" + serial + "/request", body);
            } catch (Exception e) {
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

    /** Fan speed 0..100 via M106; index 0 = part cooling, 1 = aux, 2 = chamber. */
    public void setFanSpeed(int fanIndex, int percent, Listener l) {
        int value = Math.max(0, Math.min(100, percent)) * 255 / 100;
        publish("{\"print\":{\"sequence_id\":\"" + (sequence++) + "\",\"command\":\"gcode_line\","
                + "\"param\":\"M106 P" + fanIndex + " S" + value + "\"}}", l);
    }

    @Override public Status status() { return status; }

    private void setState(State s, String detail) {
        state = s;
        Listener l = listener;
        if (l != null) l.onStateChanged(s, detail);
    }

    /** Parses the printer's JSON report; unknown fields are ignored so firmware changes degrade. */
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
            if (print.has("gcode_file")) s.jobName = print.optString("gcode_file", s.jobName);
            if (print.has("mc_remaining_time")) s.remainingMinutes = print.optInt("mc_remaining_time", s.remainingMinutes);
            JSONArray lights = print.optJSONArray("lights_report");
            if (lights != null) {
                for (int i = 0; i < lights.length(); i++) {
                    JSONObject l = lights.optJSONObject(i);
                    if (l == null) continue;
                    if ("chamber_light".equals(l.optString("node")))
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
