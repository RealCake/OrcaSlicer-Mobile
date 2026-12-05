package ru.ytkab0bp.slicebeam.remote;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Minimal MQTT 3.1.1 client: CONNECT/SUBSCRIBE/PUBLISH(qos0)/PING, just enough to talk to a Bambu
 * printer's local broker.
 *
 * The printer presents a self-signed certificate and authenticates with the access code, so the TLS
 * layer trusts the peer without verification. That is acceptable for a LAN link to a printer you
 * already paired with, and it is the same model the desktop integrations use; it must not be reused
 * for the cloud backends.
 */
public final class MqttLiteClient {
    public interface Callback {
        void onMessage(String topic, byte[] payload);
        void onClosed(String reason);
    }

    private final String host;
    private final int port;
    private final String clientId;
    private final String username;
    private final String password;
    private final Callback callback;

    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private Thread reader;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile int packetId = 1;

    public MqttLiteClient(String host, int port, String clientId, String username, String password, Callback cb) {
        this.host = host;
        this.port = port;
        this.clientId = clientId;
        this.username = username;
        this.password = password;
        this.callback = cb;
    }

    /** Blocking connect + MQTT handshake; throws on failure. */
    public void connect(int timeoutMs) throws IOException {
        SSLContext ctx;
        try {
            ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] chain, String authType) { }
                @Override public void checkServerTrusted(X509Certificate[] chain, String authType) { }
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }}, new java.security.SecureRandom());
        } catch (java.security.GeneralSecurityException e) {
            throw new IOException("TLS initialisation failed: " + e, e);
        }

        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket();
        s.connect(new InetSocketAddress(host, port), timeoutMs);
        s.setSoTimeout(20_000);   // lets the read loop send PINGREQ while the printer is quiet
        s.startHandshake();
        socket = s;
        in = s.getInputStream();
        out = s.getOutputStream();

        sendConnect();
        byte[] ack = readPacket();
        if (ack == null || ack.length < 4 || (ack[0] & 0xFF) != 0x20)
            throw new IOException("No CONNACK from broker");
        int rc = ack[3] & 0xFF;
        if (rc != 0) throw new IOException("Broker refused connection, code " + rc);

        running.set(true);
        reader = new Thread(this::readLoop, "mqtt-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void sendConnect() throws IOException {
        byte[] id = clientId.getBytes(StandardCharsets.UTF_8);
        byte[] user = username.getBytes(StandardCharsets.UTF_8);
        byte[] pass = password.getBytes(StandardCharsets.UTF_8);

        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        writeUtf(body, "MQTT");
        body.write(4);                                  // protocol level 3.1.1
        body.write(0xC2);                               // username + password + clean session
        body.write(0); body.write(60);                  // keepalive 60s
        writeBinary(body, id);
        writeBinary(body, user);
        writeBinary(body, pass);

        byte[] payload = body.toByteArray();
        out.write(0x10);
        writeRemainingLength(out, payload.length);
        out.write(payload);
        out.flush();
    }

    public void subscribe(String topic) throws IOException {
        byte[] t = topic.getBytes(StandardCharsets.UTF_8);
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        int pid = nextPacketId();
        body.write((pid >> 8) & 0xFF); body.write(pid & 0xFF);
        writeBinary(body, t);
        body.write(0);                                  // requested QoS 0
        byte[] payload = body.toByteArray();
        synchronized (this) {
            out.write(0x82);                            // SUBSCRIBE
            writeRemainingLength(out, payload.length);
            out.write(payload);
            out.flush();
        }
    }

    public void publish(String topic, String message) throws IOException {
        byte[] t = topic.getBytes(StandardCharsets.UTF_8);
        byte[] m = message.getBytes(StandardCharsets.UTF_8);
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        writeBinary(body, t);
        body.write(m, 0, m.length);
        byte[] payload = body.toByteArray();
        synchronized (this) {
            out.write(0x30);                            // PUBLISH qos0
            writeRemainingLength(out, payload.length);
            out.write(payload);
            out.flush();
        }
    }

    private void readLoop() {
        String reason = "disconnected";
        try {
            long lastPing = System.currentTimeMillis();
            while (running.get()) {
                byte[] pkt;
                try {
                    pkt = readPacket();
                } catch (java.net.SocketTimeoutException idle) {
                    // No report for a while: this is the point where a keepalive must go out,
                    // otherwise the broker drops an idle client and every later publish fails.
                    if (System.currentTimeMillis() - lastPing > 20_000) {
                        synchronized (this) { out.write(0xC0); out.write(0x00); out.flush(); }
                        lastPing = System.currentTimeMillis();
                    }
                    continue;
                }
                if (pkt == null) { reason = "broker closed the connection"; break; }
                int type = (pkt[0] & 0xFF) >> 4;
                if (type == 3) {                        // PUBLISH
                    int qos = ((pkt[0] & 0xFF) >> 1) & 0x03;
                    int pos = 2;
                    int tlen = ((pkt[pos] & 0xFF) << 8) | (pkt[pos + 1] & 0xFF);
                    pos += 2;
                    String topic = new String(pkt, pos, tlen, StandardCharsets.UTF_8);
                    pos += tlen;
                    if (qos > 0) pos += 2;              // packet id
                    byte[] payload = new byte[Math.max(0, pkt.length - pos)];
                    System.arraycopy(pkt, pos, payload, 0, payload.length);
                    if (callback != null) callback.onMessage(topic, payload);
                }
            }
        } catch (Exception e) {
            reason = e.toString();
        } finally {
            running.set(false);
            closeQuietly();
            if (callback != null) callback.onClosed(reason);
        }
    }

    /** Reads one MQTT packet: fixed header + remaining length + body. */
    private byte[] readPacket() throws IOException {
        int first = in.read();
        if (first < 0) return null;
        int multiplier = 1, length = 0, digit;
        do {
            digit = in.read();
            if (digit < 0) throw new EOFException();
            length += (digit & 0x7F) * multiplier;
            multiplier *= 128;
        } while ((digit & 0x80) != 0);

        byte[] body = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(body, off, length - off);
            if (n < 0) throw new EOFException();
            off += n;
        }
        byte[] pkt = new byte[length + 2];
        pkt[0] = (byte) first;
        pkt[1] = (byte) length;
        System.arraycopy(body, 0, pkt, 2, length);
        return pkt;
    }

    private int nextPacketId() {
        int id = packetId++;
        if (packetId > 65000) packetId = 1;
        return id;
    }

    public void disconnect() {
        // Called from the UI thread: closing the socket is enough, writing a polite DISCONNECT here
        // performed a TLS write on the main thread and raised NetworkOnMainThreadException.
        running.set(false);
        closeQuietly();
        Thread r = reader;
        if (r != null) r.interrupt();
    }

    private void closeQuietly() {
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        socket = null;
    }

    private static void writeUtf(java.io.ByteArrayOutputStream out, String s) throws IOException {
        writeBinary(out, s.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeBinary(java.io.ByteArrayOutputStream out, byte[] b) throws IOException {
        out.write((b.length >> 8) & 0xFF);
        out.write(b.length & 0xFF);
        out.write(b, 0, b.length);
    }

    private static void writeRemainingLength(OutputStream out, int length) throws IOException {
        do {
            int digit = length % 128;
            length /= 128;
            if (length > 0) digit |= 0x80;
            out.write(digit);
        } while (length > 0);
    }
}
