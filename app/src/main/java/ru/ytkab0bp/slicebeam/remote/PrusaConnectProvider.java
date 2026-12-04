package ru.ytkab0bp.slicebeam.remote;

import android.content.Context;

/**
 * Prusa Connect backend. Placeholder: the provider contract, gating by printer profile and the tab
 * entry are ready, but the Connect API (prusa-connect.com, bearer token) is not implemented yet.
 */
public final class PrusaConnectProvider implements RemoteProvider {
    @Override public String id() { return "prusa-connect"; }

    @Override public String displayName() { return "Prusa Connect"; }

    @Override public boolean supports(RemotePrinterProfile profile) { return profile.isPrusa(); }

    @Override public boolean isImplemented() { return false; }

    @Override public String unavailableReason() {
        return "Prusa Connect is not implemented yet (needs an account token and the Connect REST API).";
    }

    @Override
    public void connect(Context ctx, RemotePrinterProfile profile, RemoteConnectionSettings settings, Listener listener) {
        listener.onStateChanged(State.ERROR, "Prusa Connect is not implemented");
    }

    @Override public void disconnect() { }

    @Override
    public void sendCommand(Command command, Listener listener) {
        listener.onStateChanged(State.ERROR, "Prusa Connect is not implemented");
    }

    @Override public Status status() { return null; }
}
