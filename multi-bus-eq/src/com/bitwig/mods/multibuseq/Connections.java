package com.bitwig.mods.multibuseq;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Project-owned bindings. Names are diagnostic labels, never lookup keys. */
final class Connections {
    static final int MAX_ENTRIES = 128;
    static final int MAX_CHARACTERS = 131072;
    record Entry(UUID track, UUID device, String name, boolean visible, boolean spectrum, Double fallRate) {
        Entry(UUID track, UUID device, String name, boolean visible, boolean spectrum) { this(track, device, name, visible, spectrum, null); }
        Entry(UUID track, UUID device, String name, boolean visible) { this(track, device, name, visible, true); }
        Entry {
            if (track == null || device == null || name == null || name.length() > 512) throw new IllegalArgumentException("Invalid EQ connection");
            if (fallRate != null && !(fallRate >= 0 && fallRate <= 24)) throw new IllegalArgumentException("Invalid analyzer speed");
        }
        Entry visibility(boolean value) { return new Entry(track, device, name, value, spectrum, fallRate); }
        Entry spectrum(boolean value) { return new Entry(track, device, name, visible, value, fallRate); }
        Entry rate(Double value) { return new Entry(track, device, name, visible, spectrum, value); }
    }
    private final List<Entry> entries;
    record Link(UUID first, UUID second) {
        Link { if (first == null || second == null || first.equals(second)) throw new IllegalArgumentException("Choose two different EQs"); }
        UUID partner(UUID device) { return first.equals(device) ? second : second.equals(device) ? first : null; }
    }
    private final List<Link> links;

    Connections(List<Entry> entries) { this(entries, List.of()); }
    Connections(List<Entry> entries, List<Link> links) {
        if (entries.size() > MAX_ENTRIES) throw new IllegalArgumentException("At most 128 EQs can be connected");
        var devices = new HashSet<UUID>();
        for (Entry entry : entries) {
            if (!devices.add(entry.device())) throw new IllegalArgumentException("Duplicate EQ connection");
        }
        var linked = new HashSet<UUID>();
        for (Link link : links) if (!devices.contains(link.first()) || !devices.contains(link.second()) || !linked.add(link.first()) || !linked.add(link.second())) throw new IllegalArgumentException("Each EQ can have one inverse partner");
        this.entries = List.copyOf(entries);
        this.links = List.copyOf(links);
    }
    static Connections empty() { return new Connections(List.of()); }
    List<Entry> entries() { return entries; }
    List<Link> links() { return links; }
    UUID partner(UUID device) { return links.stream().map(link -> link.partner(device)).filter(java.util.Objects::nonNull).findFirst().orElse(null); }
    Connections inProjectOrder(List<UUID> order) {
        var position = new HashMap<UUID, Integer>();
        for (UUID id : order) position.putIfAbsent(id, position.size());
        return new Connections(entries.stream().sorted(java.util.Comparator.comparingInt(e -> position.getOrDefault(e.track(), Integer.MAX_VALUE))).toList(), links);
    }
    Connections connect(Entry entry) {
        var copy = new ArrayList<>(entries);
        copy.removeIf(old -> old.device().equals(entry.device()));
        copy.add(entry);
        return new Connections(copy, links);
    }
    Connections remove(UUID device) { return new Connections(entries.stream().filter(e -> !e.device().equals(device)).toList(), links.stream().filter(link -> link.partner(device) == null).toList()); }
    Connections visibility(UUID device) {
        return new Connections(entries.stream().map(e -> e.device().equals(device) ? e.visibility(!e.visible()) : e).toList(), links);
    }
    Connections spectrum(UUID device) {
        return new Connections(entries.stream().map(e -> e.device().equals(device) ? e.spectrum(!e.spectrum()) : e).toList(), links);
    }
    Connections rates(java.util.Set<UUID> devices, Double rate) {
        return new Connections(entries.stream().map(e -> devices.contains(e.device()) ? e.rate(rate) : e).toList(), links);
    }
    Connections unlink(UUID device) { return new Connections(entries, links.stream().filter(link -> link.partner(device) == null).toList()); }
    Connections link(UUID first, UUID second) {
        var copy = new ArrayList<>(unlink(first).unlink(second).links()); copy.add(new Link(first, second));
        return new Connections(entries, copy);
    }
    String encode() {
        var root = new JsonObject(); root.addProperty("format", 2);
        var array = new JsonArray();
        for (Entry entry : entries) {
            var item = new JsonObject(); item.addProperty("track", entry.track().toString());
            item.addProperty("device", entry.device().toString()); item.addProperty("name", entry.name());
            item.addProperty("visible", entry.visible()); item.addProperty("spectrum", entry.spectrum());
            if (entry.fallRate() != null) item.addProperty("fallRate", entry.fallRate());
            array.add(item);
        }
        root.add("connections", array);
        var pairs = new JsonArray();
        for (Link link : links) { var pair = new JsonObject(); pair.addProperty("first", link.first().toString()); pair.addProperty("second", link.second().toString()); pairs.add(pair); }
        root.add("links", pairs);
        return root.toString();
    }
    static Connections decode(String text) {
        if (text == null || text.isEmpty()) return empty();
        if (text.length() > MAX_CHARACTERS) throw new IllegalArgumentException("EQ connections exceed the size limit");
        try {
            var root = JsonParser.parseString(text).getAsJsonObject();
            if (!root.has("format") || !List.of("1", "2").contains(root.get("format").getAsString())) throw new IllegalArgumentException("Unsupported EQ connections format");
            var array = root.getAsJsonArray("connections");
            if (array == null || array.size() > MAX_ENTRIES) throw new IllegalArgumentException("Invalid EQ connections list");
            var entries = new ArrayList<Entry>();
            for (var element : array) {
                var item = element.getAsJsonObject();
                if (!item.get("visible").isJsonPrimitive() || !item.getAsJsonPrimitive("visible").isBoolean()) throw new IllegalArgumentException("Invalid curve visibility");
                if (item.has("spectrum") && (!item.get("spectrum").isJsonPrimitive() || !item.getAsJsonPrimitive("spectrum").isBoolean())) throw new IllegalArgumentException("Invalid spectrum visibility");
                entries.add(new Entry(uuid(item.get("track").getAsString()), uuid(item.get("device").getAsString()),
                        item.get("name").getAsString(), item.get("visible").getAsBoolean(), !item.has("spectrum") || item.get("spectrum").getAsBoolean(),
                        item.has("fallRate") ? item.get("fallRate").getAsDouble() : null));
            }
            var links = new ArrayList<Link>();
            if (root.get("format").getAsString().equals("2")) {
                var pairs = root.getAsJsonArray("links");
                if (pairs == null || pairs.size() > MAX_ENTRIES / 2) throw new IllegalArgumentException("Invalid inverse links");
                for (var pair : pairs) { var item = pair.getAsJsonObject(); links.add(new Link(uuid(item.get("first").getAsString()), uuid(item.get("second").getAsString()))); }
            }
            return new Connections(entries, links);
        } catch (RuntimeException failure) { throw new IllegalArgumentException("Cannot read Multi Bus EQ connections; stored data was preserved", failure); }
    }
    private static UUID uuid(String text) {
        UUID id = UUID.fromString(text);
        if (!id.toString().equals(text)) throw new IllegalArgumentException("Invalid persistent identity");
        return id;
    }
}
