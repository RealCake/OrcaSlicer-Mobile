package ru.ytkab0bp.slicebeam.remote;

import android.content.Context;

import java.util.List;

/**
 * A remote-control backend for one printing ecosystem (Bambu LAN, Prusa Connect, ...).
 *
 * Providers are discovered through {@link java.util.ServiceLoader} (see
 * META-INF/services/ru.ytkab0bp.slicebeam.remote.RemoteProvider), so adding a backend means adding
 * a class and one service line: nothing in the UI or the registry knows the concrete types.
 *
 * A provider is only offered when {@link #supports(RemotePrinterProfile)} accepts the printer
 * selected in the current project, which keeps tabs/actions from appearing for printers whose
 * backend is not implemented yet.
 */
public interface RemoteProvider {
    enum State { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

    /** Stable id, e.g. "bambu-lan". Used for persistence. */
    String id();

    /** Short name shown in the Remote tab. */
    String displayName();

    /** Whether this backend can control the given printer profile. */
    boolean supports(RemotePrinterProfile profile);

    /** True when the backend is fully implemented; stubs report false so the UI can label them. */
    default boolean isImplemented() { return true; }

    /** Human readable note shown for stub/unavailable providers. */
    default String unavailableReason() { return null; }

    /** Called on the UI thread; implementations must do network work on their own thread. */
    void connect(Context ctx, RemotePrinterProfile profile, RemoteConnectionSettings settings, Listener listener);

    void disconnect();

    /** Sends a high-level command; unsupported commands must report an error, never silently pass. */
    void sendCommand(Command command, Listener listener);

    /** Last known status, or null before the first report. */
    Status status();

    interface Listener {
        void onStateChanged(State state, String detail);
        void onStatus(Status status);
    }

    enum Command { PAUSE, RESUME, STOP, LIGHT_ON, LIGHT_OFF }

    /** Live values parsed from the printer's status report. */
    final class Status {
        public String state = "";           // printer-side state, e.g. RUNNING/PAUSE/FINISH
        public int progress;                // 0..100
        public double nozzleTemp, nozzleTarget;
        public double bedTemp, bedTarget;
        public String jobName = "";
        public int remainingMinutes = -1;
        public boolean lightOn;

        public boolean isPrinting() {
            return "RUNNING".equalsIgnoreCase(state) || "PREPARE".equalsIgnoreCase(state);
        }

        public boolean isPaused() {
            return "PAUSE".equalsIgnoreCase(state);
        }
    }

    /** Connection parameters collected by the UI (host/access code/serial), persisted per device. */
    final class RemoteConnectionSettings {
        public String host = "";
        public int port = 8883;
        public String serial = "";
        public String accessCode = "";

        public boolean isComplete() {
            return host != null && !host.trim().isEmpty()
                    && serial != null && !serial.trim().isEmpty()
                    && accessCode != null && !accessCode.trim().isEmpty();
        }
    }

    /** Commands a provider exposes to the UI, so buttons are driven by capability, not type checks. */
    default List<Command> supportedCommands() {
        return java.util.Arrays.asList(Command.PAUSE, Command.RESUME, Command.STOP);
    }
}
