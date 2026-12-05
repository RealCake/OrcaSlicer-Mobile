package ru.ytkab0bp.slicebeam.remote;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashMap;
import java.util.Map;

import ru.ytkab0bp.slicebeam.SliceBeam;
import ru.ytkab0bp.slicebeam.config.ConfigObject;

/**
 * The printer selected by the current project, reduced to what remote backends need.
 *
 * Everything is derived from the engine's generated printer config, so the Remote tab follows the
 * project's printer choice instead of keeping its own copy of it.
 */
public final class RemotePrinterProfile {
    public final String vendor;      // printer_vendor as written by the preset
    public final String model;       // printer_model
    public final String preset;      // printer_settings_id
    public final String serial;      // printer_serial / printer_sn when the preset carries it
    public final String host;        // print_host when the preset carries it

    private RemotePrinterProfile(String vendor, String model, String preset, String serial, String host) {
        this.vendor = vendor == null ? "" : vendor;
        this.model = model == null ? "" : model;
        this.preset = preset == null ? "" : preset;
        this.serial = serial == null ? "" : serial;
        this.host = host == null ? "" : host;
    }

    public static final RemotePrinterProfile EMPTY = new RemotePrinterProfile("", "", "", "", "");

    /**
     * Loads the printer selected in the project.
     *
     * The selection lives in SliceBeam.CONFIG.presets ("printer" -> preset title); the generated
     * slicer_current.ini only exists after config generation, so reading that file used to return a
     * stale printer (Bambu entries stayed visible after switching to an Ender). The INI is kept
     * only as a fallback for the very first run.
     */
    public static RemotePrinterProfile loadCurrent(Context ctx) {
        RemotePrinterProfile selected = loadSelectedPreset();
        if (selected != null) return selected;
        return loadFromGeneratedConfig();
    }

    private static RemotePrinterProfile loadSelectedPreset() {
        try {
            if (SliceBeam.CONFIG == null || SliceBeam.CONFIG.presets == null) return null;
            String name = SliceBeam.CONFIG.presets.get("printer");
            if (name == null || name.isEmpty()) return null;
            ConfigObject printer = SliceBeam.CONFIG.findPrinter(name);
            if (printer == null) return null;

            String host = printer.get("print_host");
            if (host == null) host = printer.get("printer_host");
            String serial = printer.get("printer_serial");
            if (serial == null) serial = printer.get("printer_sn");
            return new RemotePrinterProfile(printer.get("printer_vendor"), printer.get("printer_model"),
                    printer.getTitle(), serial, host);
        } catch (Throwable t) {
            return null;
        }
    }

    private static RemotePrinterProfile loadFromGeneratedConfig() {
        Map<String, String> values = new HashMap<>();
        try {
            File cfg = SliceBeam.getCurrentConfigFile();
            if (cfg != null && cfg.isFile()) {
                try (BufferedReader br = new BufferedReader(new FileReader(cfg))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        int eq = line.indexOf('=');
                        if (eq <= 0) continue;
                        String key = line.substring(0, eq).trim();
                        String val = line.substring(eq + 1).trim();
                        if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2)
                            val = val.substring(1, val.length() - 1);
                        switch (key) {
                            case "printer_vendor":
                            case "printer_model":
                            case "printer_settings_id":
                            case "printer_serial":
                            case "printer_sn":
                            case "print_host":
                            case "printer_host":
                                values.put(key, val);
                                break;
                            default:
                                break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // A missing or partial config simply yields an empty profile: no provider is offered.
        }
        String host = values.get("print_host");
        if (host == null) host = values.get("printer_host");
        String serial = values.get("printer_serial");
        if (serial == null) serial = values.get("printer_sn");
        return new RemotePrinterProfile(values.get("printer_vendor"), values.get("printer_model"),
                values.get("printer_settings_id"), serial, host);
    }

    public boolean isEmpty() {
        return vendor.isEmpty() && model.isEmpty() && preset.isEmpty();
    }

    /** True for Bambu Lab machines, whose LAN protocol the bundled backend speaks. */
    public boolean isBambu() {
        String v = (vendor + " " + model + " " + preset).toLowerCase();
        return v.contains("bambu") || v.contains("bbl") || model.startsWith("A1") || model.startsWith("X1")
                || model.startsWith("P1") || model.startsWith("H2") || model.startsWith("A2");
    }

    public boolean isPrusa() {
        String v = (vendor + " " + model + " " + preset).toLowerCase();
        return v.contains("prusa") || v.contains("core one") || v.contains("mk4") || v.contains("mk3");
    }

    @Override
    public String toString() {
        if (isEmpty()) return "no printer selected";
        String name = preset.isEmpty() ? model : preset;
        return name.isEmpty() ? vendor : name;
    }
}
