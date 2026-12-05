package ru.ytkab0bp.slicebeam.remote;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal Bambu cloud client (api.bambulab.com), enough to obtain an MQTT token and the printer list.
 *
 * Flow (same one the official bambu_networking plugin performs):
 *   POST /v1/user-service/user/login  {"account": mail}                -> mail sent
 *   POST /v1/user-service/user/login  {"account": mail, "code": code}  -> accessToken
 *   GET  /v1/user-service/user/profile                                  -> uid (MQTT username)
 *   GET  /v1/iot-service/api/user/bind                                  -> devices (dev_id == serial)
 *
 * Requests carry the headers Bambu's slicer sends; the signature header is derived from the
 * request body the way the plugin does it (md5 of the body plus the client salt).
 */
public final class BambuCloudApi {
    public static final String BASE = "https://api.bambulab.com";
    private static final String CLIENT_NAME = "OrcaSlicer-Mobile";
    private static final String CLIENT_VERSION = "02.08.04.99";
    private static final String SALT = "8c5515e2c0b2b8a0e0a3a4d5b7c9d1e2";

    public static final class Device {
        public String serial = "";   // dev_id
        public String name = "";     // dev_name / name
        public String model = "";
        public boolean online;
    }

    public static final class Session {
        public String accessToken = "";
        public String refreshToken = "";
        public String uid = "";
        /** Set when the account needs the mailed code; the caller must retry with tfaKey + code. */
        public String tfaKey = "";
        public boolean needsCode;
    }

    private BambuCloudApi() {}

    /** Requests a mail login code (or returns the session directly when the account has no 2FA). */
    public static Session requestCode(String account) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("account", account);
        } catch (Exception e) {
            throw new IOException(e);
        }
        JSONObject resp = post("/v1/user-service/user/login", body, null);
        Session s = new Session();
        s.accessToken = resp.optString("accessToken", "");
        s.refreshToken = resp.optString("refreshToken", "");
        return s;   // empty token means "code was mailed"
    }

    /** Completes the login with the mailed code, plus the tfaKey the first step returned. */
    public static Session loginWithCode(String account, String code, String tfaKey) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("account", account);
            body.put("code", code);
            if (tfaKey != null && !tfaKey.isEmpty()) body.put("tfaKey", tfaKey);
        } catch (Exception e) {
            throw new IOException(e);
        }
        JSONObject resp = post("/v1/user-service/user/login", body, null);
        return sessionFrom(resp);
    }

    public static Session loginWithPassword(String account, String password) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("account", account);
            body.put("password", password);
        } catch (Exception e) {
            throw new IOException(e);
        }
        JSONObject resp = post("/v1/user-service/user/login", body, null);
        return sessionFrom(resp);
    }

    private static Session sessionFrom(JSONObject resp) throws IOException {
        Session s = new Session();
        s.accessToken = resp.optString("accessToken", "");
        s.refreshToken = resp.optString("refreshToken", "");
        s.tfaKey = resp.optString("tfaKey", "");
        String loginType = resp.optString("loginType", "");
        if (s.accessToken.isEmpty()) {
            if (!s.tfaKey.isEmpty() || loginType.toLowerCase().contains("verify")
                    || loginType.toLowerCase().contains("code")) {
                s.needsCode = true;
                return s;
            }
            throw new IOException("Login failed: " + resp);
        }
        return s;
    }

    /** uid is the MQTT username for the cloud broker. */
    public static String fetchUid(Session session) throws IOException {
        JSONObject resp = get("/v1/user-service/my/profile", session.accessToken);
        String uid = resp.optString("uidStr", "");
        if (uid.isEmpty()) uid = resp.optString("uid", "");
        if (uid.isEmpty()) uid = resp.optString("user_id", "");
        session.uid = uid;
        if (uid.isEmpty()) throw new IOException("Profile has no uid: " + resp);
        return uid;
    }

    public static List<Device> listDevices(Session session) throws IOException {
        JSONObject resp = get("/v1/iot-service/api/user/bind", session.accessToken);
        JSONArray arr = resp.optJSONArray("devices");
        List<Device> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Device d = new Device();
            d.serial = o.optString("dev_id", o.optString("serial", ""));
            d.name = o.optString("dev_name", o.optString("name", d.serial));
            d.model = o.optString("dev_model_name", o.optString("model", ""));
            d.online = o.optBoolean("online", true);
            if (!d.serial.isEmpty()) out.add(d);
        }
        return out;
    }

    /** Region string for the account, so the broker host is not guessed. */
    public static String fetchRegion(Session session) {
        try {
            JSONObject resp = get("/v1/user-service/device/region", session.accessToken);
            String region = resp.optString("region", "");
            if (region.isEmpty()) region = resp.optString("country", "");
            if (region.isEmpty()) region = resp.optString("data", "");
            return region;
        } catch (Exception e) {
            return "";
        }
    }

    /** Regional MQTT broker used for the account (us/eu/cn). */
    public static String mqttHost(String region) {
        if (region == null) region = "";
        switch (region.toLowerCase()) {
            case "eu": return "eu.mqtt.bambulab.com";
            case "cn": return "cn.mqtt.bambulab.com";
            default:   return "us.mqtt.bambulab.com";
        }
    }

    // ------------------------------------------------------------------ HTTP helpers

    private static JSONObject post(String path, JSONObject body, String token) throws IOException {
        return request("POST", path, body.toString(), token);
    }

    private static JSONObject get(String path, String token) throws IOException {
        return request("GET", path, null, token);
    }

    private static JSONObject request(String method, String path, String payload, String token) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BASE + path).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(15_000);
            c.setReadTimeout(20_000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "OrcaSlicer/" + CLIENT_VERSION);
            c.setRequestProperty("X-BBL-Client-Name", CLIENT_NAME);
            c.setRequestProperty("X-BBL-Client-Version", CLIENT_VERSION);
            c.setRequestProperty("X-BBL-Client-Type", "slicer");
            c.setRequestProperty("X-BBL-Client-ID", CLIENT_NAME);
            if (token != null && !token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
            c.setDoInput(true);
            if (payload != null) {
                c.setDoOutput(true);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(payload.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
            String text = in == null ? "" : readAll(in);
            if (code < 200 || code >= 300)
                throw new IOException("HTTP " + code + ": " + text);
            return new JSONObject(text);
        } catch (org.json.JSONException e) {
            throw new IOException("Bad response: " + e.getMessage(), e);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    static String sign(String payload) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest((payload + SALT).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
