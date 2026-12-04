package ru.ytkab0bp.slicebeam.remote;

import android.content.Context;

/**
 * Bambu cloud backend: the cloud/TUTK half of the open-bamboo-networking port.
 *
 * Not implemented yet. It exists as a provider so the Remote tab can explain the gap instead of
 * hiding it, and so the OBN configuration lives next to the code that will consume it:
 *
 *   block_cloud            0
 *   cloud_print            cloud_only
 *   client_name            BambuStudio
 *   prefer_lan_over_tutk   0
 *
 * The remaining work is the account/MQTT-over-cloud handshake, the TUTK tunnel for camera and
 * remote print start, and FTPS upload of the sliced 3MF.
 */
public final class BambuCloudProvider implements RemoteProvider {
    @Override public String id() { return "bambu-cloud"; }

    @Override public String displayName() { return "Bambu Cloud"; }

    @Override public boolean supports(RemotePrinterProfile profile) { return profile.isBambu(); }

    @Override public boolean isImplemented() { return false; }

    @Override public String unavailableReason() {
        return "Cloud mode (TUTK) is not ported yet. Use Bambu Lab (LAN) for control over your local "
                + "network, or wait for the TUTK tunnel: block_cloud=" + (BambuLanProvider.OBN_BLOCK_CLOUD ? 1 : 0)
                + ", cloud_print=" + BambuLanProvider.OBN_CLOUD_PRINT
                + ", client_name=" + BambuLanProvider.OBN_CLIENT_NAME
                + ", prefer_lan_over_tutk=" + (BambuLanProvider.OBN_PREFER_LAN_OVER_TUTK ? 1 : 0);
    }

    @Override
    public void connect(Context ctx, RemotePrinterProfile profile, RemoteConnectionSettings settings, Listener listener) {
        listener.onStateChanged(State.ERROR, "Cloud mode is not implemented");
    }

    @Override public void disconnect() { }

    @Override
    public void sendCommand(Command command, Listener listener) {
        listener.onStateChanged(State.ERROR, "Cloud mode is not implemented");
    }

    @Override public Status status() { return null; }
}
