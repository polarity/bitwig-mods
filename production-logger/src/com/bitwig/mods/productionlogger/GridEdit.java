package com.bitwig.mods.productionlogger;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

record GridEdit(String type, Grid grid, Module module, Parameter parameter, Port input, Object before, Object after)
        implements RecordedEdit {
    record Grid(long id, String name) {}
    record Module(long id, String name, String module_uuid) {}
    record Parameter(String id, String name) {}
    record Port(Module module, String port_id, String name) {
        String label() { return module.name() + " / " + name; }
    }
    record Position(int x, int y) {
        @Override public String toString() { return "(" + x + ", " + y + ")"; }
    }
    record Value(Object value, String display, Double normalized) {
        @Override public String toString() { return display; }
    }
    record Gesture(long grid, long module, String control) {}

    @Override public String kind() {
        if (!type.equals("cable_changed")) return type;
        if (before == null) return "cable_connected";
        return after == null ? "cable_disconnected" : "cable_replaced";
    }

    @Override public Gesture gesture() {
        return switch (type) {
            case "module_moved" -> new Gesture(grid.id(), module.id(), null);
            case "parameter_changed" -> new Gesture(grid.id(), module.id(), parameter.id());
            default -> null;
        };
    }

    @Override public GridEdit through(RecordedEdit next) {
        var latest = (GridEdit) next;
        return new GridEdit(type, latest.grid, latest.module, latest.parameter, latest.input, before, latest.after);
    }

    @Override public boolean changed() {
        if (before instanceof Value old && after instanceof Value current) {
            return !Objects.equals(old.value(), current.value());
        }
        return !Objects.equals(before, after);
    }

    @Override public String summary() {
        String action = switch (kind()) {
            case "module_added" -> "Added " + module.name() + " at " + after;
            case "module_removed" -> "Removed " + module.name() + " from " + before;
            case "module_moved" -> "Moved " + module.name() + " from " + before + " to " + after;
            case "module_text_changed" -> "Changed module text from " + quote(before) + " to " + quote(after);
            case "parameter_changed" -> "Changed " + module.name() + " / " + parameter.name() + " from " + before + " to " + after;
            case "cable_connected" -> "Connected " + ((Port) after).label() + " to " + input.label();
            case "cable_disconnected" -> "Disconnected " + ((Port) before).label() + " from " + input.label();
            case "cable_replaced" -> "Rewired " + input.label() + " from " + ((Port) before).label() + " to " + ((Port) after).label();
            default -> throw new IllegalStateException("Unknown Grid event: " + type);
        };
        return grid.name() + " — " + action + ".";
    }

    private static String quote(Object value) {
        return "\"" + (value == null ? "" : value) + "\"";
    }

    @Override public Map<String, Object> data() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("grid", grid);
        data.put("module", module);
        if (parameter != null) data.put("parameter", parameter);
        if (input != null) data.put("input", input);
        data.put("before", before);
        data.put("after", after);
        return data;
    }

}
