package ru.ytkab0bp.slicebeam.remote;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.ServiceLoader;

import ru.ytkab0bp.slicebeam.utils.Prefs;

/**
 * Discovers {@link RemoteProvider} implementations through {@link ServiceLoader}.
 *
 * No provider is referenced by name here: the UI asks for the ones that accept the current
 * printer profile, so a project that has no remote-capable printer never loads a backend and the
 * Remote tab stays empty by construction.
 */
public final class RemoteProviderRegistry {
    private static List<RemoteProvider> cached;

    private RemoteProviderRegistry() {}

    /** All installed providers, regardless of the current printer. */
    public static synchronized List<RemoteProvider> all() {
        if (cached == null) {
            List<RemoteProvider> loaded = new ArrayList<>();
            try {
                for (RemoteProvider p : ServiceLoader.load(RemoteProvider.class)) loaded.add(p);
            } catch (Throwable ignored) {
                // A malformed service entry must not break the Remote tab.
            }
            cached = Collections.unmodifiableList(loaded);
        }
        return cached;
    }

    /**
     * Providers that can drive {@code profile}. Stubs whose {@link RemoteProvider#supports} matches
     * are included so the UI can explain what is missing instead of hiding the ecosystem.
     */
    public static List<RemoteProvider> forProfile(RemotePrinterProfile profile) {
        if (profile == null || profile.isEmpty()) return Collections.emptyList();
        List<RemoteProvider> out = new ArrayList<>();
        for (Iterator<RemoteProvider> it = all().iterator(); it.hasNext(); ) {
            RemoteProvider p = it.next();
            try {
                if (p.supports(profile)) out.add(p);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    public static RemoteProvider byId(String id) {
        if (id == null) return null;
        for (RemoteProvider p : all()) if (id.equals(p.id())) return p;
        return null;
    }

    // ---- per-provider connection settings, persisted so a printer only has to be entered once ----

    private static String key(String providerId) {
        return "remote_settings_" + providerId;
    }

    public static RemoteProvider.RemoteConnectionSettings loadSettings(String providerId) {
        RemoteProvider.RemoteConnectionSettings s = new RemoteProvider.RemoteConnectionSettings();
        String raw = Prefs.getPrefs().getString(key(providerId), null);
        if (raw != null) {
            String[] parts = raw.split("\\|", -1);
            if (parts.length >= 3) {
                s.host = parts[0];
                try { s.port = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) { }
                s.serial = parts[2];
                if (parts.length >= 4) s.accessCode = parts[3];
            }
        }
        return s;
    }

    public static void saveSettings(String providerId, RemoteProvider.RemoteConnectionSettings s) {
        String raw = s.host + "|" + s.port + "|" + s.serial + "|" + s.accessCode;
        Prefs.getPrefs().edit().putString(key(providerId), raw).apply();
    }

    /** Test seam: allows replacing the discovered set. */
    public static synchronized void overrideForTests(List<RemoteProvider> providers) {
        cached = providers == null ? null : Collections.unmodifiableList(new ArrayList<>(providers));
    }
}
