package ru.ytkab0bp.slicebeam.slic3r;

import android.text.TextUtils;

import androidx.annotation.Keep;

import java.util.HashMap;
import java.util.Map;

@Keep
public class ConfigOptionDef {
    /**
     * Options whose engine label is deliberately short, because on the desktop the field sits inside a
     * group whose title supplies the missing word ("Fan speed" under "Cooling", "Outer wall" under
     * "Speed"). The phone lays every option out as a flat row with no group header, so those rows read
     * as bare "Fan speed", "Outer wall" or "First layer" and cannot be told apart.
     * <p>
     * These are the same names the desktop shows once the group is accounted for; only the ambiguous
     * ones are listed, everything else keeps the engine label.
     */
    private static final Map<String, String> DISAMBIGUATED = buildDisambiguated();

    private static Map<String, String> buildDisambiguated() {
        Map<String, String> m = new HashMap<>();

        // ---- part cooling / fans (the engine labels six different options "Fan speed") ----
        m.put("fan_min_speed", "Min fan speed");
        m.put("fan_max_speed", "Max fan speed");
        m.put("additional_cooling_fan_speed", "Auxiliary fan speed");
        m.put("first_x_layer_fan_speed", "Auxiliary fan speed, first layers");
        m.put("during_print_exhaust_fan_speed", "Exhaust fan speed, while printing");
        m.put("complete_print_exhaust_fan_speed", "Exhaust fan speed, after printing");
        m.put("full_fan_speed_layer", "Full fan speed at layer");
        m.put("additional_fan_full_speed_layer", "Full auxiliary fan speed at layer");

        // ---- first layer / other layers ----
        m.put("initial_layer_speed", "First layer speed");
        m.put("initial_layer_acceleration", "First layer acceleration");
        m.put("initial_layer_jerk", "First layer jerk");
        m.put("initial_layer_line_width", "First layer line width");
        m.put("initial_layer_travel_acceleration", "First layer travel acceleration");
        m.put("initial_layer_travel_jerk", "First layer travel jerk");

        // ---- per-feature rows that all share their feature name as the label ----
        m.put("outer_wall_line_width", "Outer wall line width");
        m.put("outer_wall_speed", "Outer wall speed");
        m.put("outer_wall_acceleration", "Outer wall acceleration");
        m.put("outer_wall_jerk", "Outer wall jerk");
        m.put("inner_wall_line_width", "Inner wall line width");
        m.put("inner_wall_speed", "Inner wall speed");
        m.put("inner_wall_acceleration", "Inner wall acceleration");
        m.put("inner_wall_jerk", "Inner wall jerk");
        m.put("top_surface_line_width", "Top surface line width");
        m.put("top_surface_speed", "Top surface speed");
        m.put("top_surface_acceleration", "Top surface acceleration");
        m.put("top_surface_jerk", "Top surface jerk");
        m.put("top_surface_filament_id", "Top surface filament");
        m.put("internal_solid_infill_line_width", "Internal solid infill line width");
        m.put("internal_solid_infill_speed", "Internal solid infill speed");
        m.put("internal_solid_infill_acceleration", "Internal solid infill acceleration");
        m.put("internal_solid_filament_id", "Internal solid infill filament");
        m.put("sparse_infill_line_width", "Sparse infill line width");
        m.put("sparse_infill_speed", "Sparse infill speed");
        m.put("sparse_infill_acceleration", "Sparse infill acceleration");
        m.put("sparse_infill_filament_id", "Sparse infill filament");
        m.put("infill_jerk", "Infill jerk");
        m.put("travel_speed", "Travel speed");
        m.put("travel_acceleration", "Travel acceleration");
        m.put("travel_jerk", "Travel jerk");
        m.put("bridge_line_width", "Bridge line width");
        m.put("bridge_acceleration", "Bridge acceleration");
        m.put("support_line_width", "Support line width");
        m.put("support_speed", "Support speed");

        // ---- heights, temperatures, limits ----
        m.put("min_layer_height", "Min layer height");
        m.put("max_layer_height", "Max layer height");
        m.put("nozzle_temperature_range_low", "Min nozzle temperature");
        m.put("nozzle_temperature_range_high", "Max nozzle temperature");
        m.put("min_resonance_avoidance_speed", "Min speed of resonance avoidance");
        m.put("max_resonance_avoidance_speed", "Max speed of resonance avoidance");
        m.put("line_width", "Default line width");
        m.put("default_jerk", "Default jerk");
        m.put("brim_width", "Brim width");
        m.put("prime_tower_brim_width", "Prime tower brim width");

        // ---- bed temperatures, one pair per plate type ----
        m.put("hot_plate_temp", "Hot plate temperature");
        m.put("hot_plate_temp_initial_layer", "Hot plate temperature, first layer");
        m.put("cool_plate_temp", "Cool plate temperature");
        m.put("cool_plate_temp_initial_layer", "Cool plate temperature, first layer");
        m.put("eng_plate_temp", "Engineering plate temperature");
        m.put("eng_plate_temp_initial_layer", "Engineering plate temperature, first layer");
        m.put("textured_plate_temp", "Textured PEI plate temperature");
        m.put("textured_plate_temp_initial_layer", "Textured PEI plate temperature, first layer");
        m.put("textured_cool_plate_temp", "Textured cool plate temperature");
        m.put("textured_cool_plate_temp_initial_layer", "Textured cool plate temperature, first layer");
        m.put("supertack_plate_temp", "Supertack plate temperature");
        m.put("supertack_plate_temp_initial_layer", "Supertack plate temperature, first layer");

        // ---- cooling / layer time ----
        m.put("fan_cooling_layer_time", "Layer time for the cooling fan");
        m.put("slow_down_layer_time", "Layer time to slow down");
        m.put("filament_flush_temp", "Flush temperature");
        m.put("filament_flush_temp_fast", "Flush temperature, fast purge");

        // ---- flow, ironing, overrides ----
        m.put("filament_flow_ratio", "Filament flow ratio");
        m.put("print_flow_ratio", "Print flow ratio");
        m.put("filament_ironing_flow", "Ironing flow, filament override");
        m.put("filament_ironing_spacing", "Ironing line spacing, filament override");
        m.put("filament_ironing_inset", "Ironing inset, filament override");
        m.put("filament_ironing_speed", "Ironing speed, filament override");

        // ---- g-code, presets, misc ----
        m.put("machine_start_gcode", "Machine start G-code");
        m.put("machine_end_gcode", "Machine end G-code");
        m.put("filament_start_gcode", "Filament start G-code");
        m.put("filament_end_gcode", "Filament end G-code");
        m.put("compatible_printers_condition", "Compatible printers condition");
        m.put("compatible_prints_condition", "Compatible prints condition");
        m.put("filament_type", "Filament type");
        m.put("support_type", "Support type");
        m.put("ooze_prevention", "Ooze prevention");
        m.put("enable_prime_tower", "Enable prime tower");
        m.put("preset_names", "Printer preset names");
        m.put("print_time", "Estimated print time");
        m.put("extruded_weight_total", "Total filament weight");

        // ---- tool changes ----
        m.put("filament_change_length_nc", "Hotend change: filament length");
        m.put("filament_ramming_travel_time_nc", "Hotend change: ramming travel time");
        m.put("filament_pre_cooling_temperature_nc", "Hotend change: pre-cooling temperature");
        m.put("filament_ramming_volumetric_speed_nc", "Hotend change: ramming volumetric speed");
        m.put("filament_prime_volume_nc", "Hotend change: prime volume");
        m.put("filament_ramming_travel_time", "Extruder change: ramming travel time");
        m.put("filament_pre_cooling_temperature", "Extruder change: pre-cooling temperature");
        m.put("filament_ramming_volumetric_speed", "Extruder change: ramming volumetric speed");

        // ---- tree support variants ----
        m.put("tree_support_branch_angle", "Tree support branch angle");
        m.put("tree_support_branch_angle_organic", "Tree support branch angle, organic");
        m.put("tree_support_branch_distance", "Tree support branch distance");
        m.put("tree_support_branch_distance_organic", "Tree support branch distance, organic");
        m.put("tree_support_branch_diameter", "Tree support branch diameter");
        m.put("tree_support_branch_diameter_organic", "Tree support branch diameter, organic");

        // ---- cut tool ----
        m.put("cut", "Cut at Z");
        m.put("cut_x", "Cut at X");
        m.put("cut_y", "Cut at Y");
        m.put("cut_grid", "Cut into grid");

        return m;
    }

    public String key;

    // What type? bool, int, string etc.
    public ConfigOptionType type = ConfigOptionType.NONE;

    // Usually empty.
    // Special values - "i_enum_open", "f_enum_open" to provide combo box for int or float selection,
    // "select_open" - to open a selection dialog (currently only a serial port selection).
    public GUIType guiType;

    // Label of the GUI input field.
    // In case the GUI input fields are grouped in some views, the label defines a short label of a grouped value,
    // while full_label contains a label of a stand-alone field.
    // The full label is shown, when adding an override parameter for an object or a modified object.
    public String label;
    public String fullLabel;

    // With which printer technology is this configuration valid?
    public PrinterTechnology printerTechnology = PrinterTechnology.UNKNOWN;

    // Category of a configuration field, from the GUI perspective.
    // One of: "Layers and Perimeters", "Infill", "Support material", "Speed", "Extruders", "Advanced", "Extrusion Width"
    public String category;

    // A tooltip text shown in the GUI.
    public String tooltip;

    // Text right from the input field, usually a unit of measurement.
    public String sidetext;

    // True for multiline strings.
    public boolean multiline;

    // For text input: If true, the GUI text box spans the complete page width.
    public boolean fullWidth;

    // Not editable. Currently only used for the display of the number of threads.
    public boolean readonly = false;

    // Height of a multiline GUI text box.
    public int height = -1;

    // Optional width of an input field.
    public int width = -1;

    // <min, max> limit of a numeric input.
    // If not set, the <min, max> is set to <INT_MIN, INT_MAX>
    // By setting min=0, only nonnegative input is allowed.
    public float min = Float.MIN_VALUE;
    public float max = Float.MAX_VALUE;

    public ConfigOptionMode mode = ConfigOptionMode.SIMPLE;

    public String defaultValue;

    public String[] enumLabels;
    public String[] enumValues;

    public String getLabel() {
        String explicit = key == null ? null : DISAMBIGUATED.get(key);
        if (!TextUtils.isEmpty(explicit)) return explicit;
        // The engine's full label is the stand-alone name the desktop shows for a field taken out of
        // its group ("Nozzle temperature" rather than the grouped "Other layers").
        if (!TextUtils.isEmpty(fullLabel)) return fullLabel;
        return TextUtils.isEmpty(label) ? key : label;
    }

    public String getFullLabel() {
        String explicit = key == null ? null : DISAMBIGUATED.get(key);
        if (!TextUtils.isEmpty(explicit)) return explicit;
        if (!TextUtils.isEmpty(fullLabel)) return fullLabel;
        return TextUtils.isEmpty(label) ? key : label;
    }

    ConfigOptionDef() {}

    public enum ConfigOptionType {
        NONE,
        // single float
        FLOAT,
        // vector of floats
        FLOATS(true),
        // single int
        INT,
        // vector of ints
        INTS(true),
        // single string
        STRING,
        // vector of strings
        STRINGS(true),
        // percent value. Currently only used for infill.
        PERCENT,
        // percents value. Currently used for retract before wipe only.
        PERCENTS(true),
        // a fraction or an absolute value
        FLOAT_OR_PERCENT,
        // vector of the above
        FLOATS_OR_PERCENTS(true),
        // single 2d point (Point2f). Currently not used.
        POINT,
        // vector of 2d points (Point2f). Currently used for the definition of the print bed and for the extruder offsets.
        POINTS(true),
        POINT3,
        // single boolean value
        BOOL,
        // vector of boolean values
        BOOLS(true),
        // a generic enum
        ENUM,
        // vector of enum values
        ENUMS;

        public final boolean list;

        ConfigOptionType() {
            this(false);
        }

        ConfigOptionType(boolean list) {
            this.list = list;
        }
    }

    public enum GUIType {
        UNDEFINED,
        // Open enums, integer value could be one of the enumerated values or something else.
        I_ENUM_OPEN,
        // Open enums, float value could be one of the enumerated values or something else.
        F_ENUM_OPEN,
        // Open enums, string value could be one of the enumerated values or something else.
        SELECT_OPEN,
        // Color picker, string value.
        COLOR,
        // Currently unused.
        SLIDER,
        // Static text
        LEGEND,
        // Vector value, but edited as a single string.
        ONE_STRING,
        // Close parameter, string value could be one of the list values.
        SELECT_CLOSE,
        // Password, string vaule is hidden by asterisk.
        PASSWORD
    }

    public enum PrinterTechnology {
        // Fused Filament Fabrication
        FFF,
        // Stereolitography
        SLA,
        // Unknown, useful for command line processing
        UNKNOWN,
        // Any technology, useful for parameters compatible with both ptFFF and ptSLA
        ANY
    }

    public enum ConfigOptionMode {
        SIMPLE,
        ADVANCED,
        EXPERT,
        UNDEFINED
    }
}
