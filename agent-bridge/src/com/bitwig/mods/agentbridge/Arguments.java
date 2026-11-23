package com.bitwig.mods.agentbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.List;

record Arguments(JsonObject json) {
    Arguments {
        if (json == null) throw invalid("Expected a JSON object.");
    }

    void only(String... keys) {
        var allowed = new HashSet<>(List.of(keys));
        for (String key : json.keySet()) {
            if (!allowed.contains(key)) throw invalid("Unknown field: " + key);
        }
    }

    boolean has(String key) { return json.has(key); }

    String string(String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw invalid(key + " must be a string.");
        }
        String text = value.getAsString();
        if (text.length() > 4096) throw invalid(key + " is too long.");
        return text;
    }

    String string(String key, String fallback) { return has(key) ? string(key) : fallback; }

    double number(String key, double min, double max) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw invalid(key + " must be a number.");
        }
        double number = value.getAsDouble();
        if (!Double.isFinite(number) || number < min || number > max) {
            throw invalid(key + " must be between " + min + " and " + max + ".");
        }
        return number;
    }

    int integer(String key, int min, int max) {
        double val = number(key, min, max);
        if (val != Math.rint(val)) throw invalid(key + " must be an integer.");
        return (int) val;
    }

    int integer(String key, int min, int max, int fallback) {
        return has(key) ? integer(key, min, max) : fallback;
    }

    boolean bool(String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw invalid(key + " must be a boolean.");
        }
        return value.getAsBoolean();
    }

    JsonObject object(String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonObject()) throw invalid(key + " must be an object.");
        return value.getAsJsonObject();
    }

    JsonArray array(String key, int max) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() > max) {
            throw invalid(key + " must be an array of at most " + max + " items.");
        }
        return value.getAsJsonArray();
    }

    static RequestError invalid(String message) { return new RequestError("invalid_arguments", message); }
}
