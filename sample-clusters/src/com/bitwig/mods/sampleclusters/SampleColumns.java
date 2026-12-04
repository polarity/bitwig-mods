package com.bitwig.mods.sampleclusters;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.nio.file.Path;

/** Persistent table configuration. Unknown measurements are never replaced with estimates. */
final class SampleColumns {
    enum Column {
        FAVORITE("★", 40), NAME("Filename", 280), CATEGORY("Category", 144), TYPE("Type", 96),
        NOTE("Note", 72), LENGTH("Length", 88), PEAK("Peak", 80), BRIGHTNESS("Brightness", 104),
        HARMONICITY("Harmonicity", 112), SIMILARITY("Similarity", 96), PATH("Path", 240),
        EXTENSION("Format", 72), SIZE("File size", 96), MODIFIED("Modified", 152),
        RATE("Sample rate", 104), BITS("Bit depth", 88), CHANNELS("Channels", 88),
        RMS("RMS", 80), NOISE("Noisiness", 104), CREST("Crest factor", 104),
        TEMPO("BPM", 80), MODE("Mode", 112), NOTE_CONFIDENCE("Note confidence", 144),
        TEMPO_CONFIDENCE("BPM confidence", 144), LIBRARY("Library", 144), FOLDER("Folder", 240),
        ADDED("Date added", 152), TAGS("Tags", 152), PITCH_CLASS("Pitch class", 104);
        final String label;
        final int width;
        Column(String label, int width) { this.label = label; this.width = width; }
    }
    static final List<Column> DEFAULT = List.of(Column.FAVORITE, Column.NAME, Column.CATEGORY,
            Column.TYPE, Column.NOTE, Column.LENGTH, Column.PEAK, Column.BRIGHTNESS, Column.HARMONICITY);
    final List<Column> visible = new ArrayList<>(DEFAULT);
    final Map<Column, Integer> widths = new HashMap<>();
    final HashSet<String> favorites = new HashSet<>();
    Column sort = Column.NAME, browseSort = Column.NAME;
    boolean descending, browseDescending, similar;
    private final Map<String, Object> state;
    private Runnable persist = () -> {};
    List<Path> roots = List.of();
    void onSave(Runnable action) { persist = action; }

    SampleColumns(Map<String, Object> state) {
        this.state = state;
        if (state.get("columns") instanceof String encoded) {
            var restored = new ArrayList<Column>();
            for (String token : encoded.split(",")) try {
                String[] parts = token.split(":");
                Column column = Column.valueOf(parts[0]);
                if (!restored.contains(column)) restored.add(column);
                if (parts.length > 1) widths.put(column, Math.clamp(Integer.parseInt(parts[1]), column==Column.FAVORITE?32:48, 800));
            } catch (IllegalArgumentException ignored) { }
            if (restored.contains(Column.NAME)) { visible.clear(); visible.addAll(restored); }
        }
        if (state.get("favorites") instanceof List<?> list) for (Object path : list)
            if (path instanceof String text) favorites.add(text);
        try {
            if (state.get("sort") instanceof String text) sort = Column.valueOf(text);
            descending = Boolean.TRUE.equals(state.get("descending"));
        } catch (IllegalArgumentException ignored) { }
    }
    int width(Column column) { return widths.getOrDefault(column, column.width); }
    void save() {
        state.put("columns", String.join(",", visible.stream().map(c -> c.name() + ":" + width(c)).toList()));
        state.put("favorites", new ArrayList<>(favorites));
        state.put("sort", (similar?browseSort:sort).name()); state.put("descending", similar?browseDescending:descending);
        persist.run();
    }
    void sortBy(Column column) {
        descending = sort == column && !descending;
        sort = column; save();
    }
    void enterSimilar() { browseSort = sort; browseDescending = descending; similar=true; sort = Column.SIMILARITY; descending = true; }
    void exitSimilar() { sort = browseSort; descending = browseDescending; similar=false; save(); }
    void defaults() { visible.clear(); visible.addAll(DEFAULT); widths.clear(); }
    void favorite(Galaxy.Point point) {
        String path = point.file().toString();
        if (!favorites.remove(path)) favorites.add(path);
        save();
    }
    List<Galaxy.Point> sorted(List<Galaxy.Point> points, Galaxy.Point reference) {
        return sorter().sort(points, reference);
    }
    /** Immutable copy of the sort settings, safe to use on a worker thread. */
    Sorter sorter() { return new Sorter(sort, descending, Set.copyOf(favorites), List.copyOf(roots)); }
    record Sorter(Column column, boolean descending, Set<String> favorites, List<Path> roots) {
        private record Entry(Galaxy.Point point, Object key, double number, String identity) {}
        List<Galaxy.Point> sort(List<Galaxy.Point> points, Galaxy.Point reference) {
            // Each key is computed once per point rather than twice per comparison.
            var entries = new ArrayList<Entry>(points.size());
            for (var point : points) {
                Object key = value(column, point, reference, favorites, roots);
                double number = key instanceof Number n ? n.doubleValue() : Double.NaN;
                entries.add(new Entry(point, key instanceof Number ? null : key == null ? null : key.toString(),
                        number, point.file().toString()));
            }
            entries.sort((a, b) -> {
                boolean leftMissing = a.key == null && Double.isNaN(a.number);
                boolean rightMissing = b.key == null && Double.isNaN(b.number);
                if (leftMissing || rightMissing) return leftMissing == rightMissing
                        ? a.identity.compareTo(b.identity) : leftMissing ? 1 : -1;
                int order = a.key == null && b.key == null ? Double.compare(a.number, b.number)
                        : String.CASE_INSENSITIVE_ORDER.compare(text(a), text(b));
                if (descending) order = -order;
                return order == 0 ? a.identity.compareTo(b.identity) : order;
            });
            var result = new ArrayList<Galaxy.Point>(entries.size());
            for (var entry : entries) result.add(entry.point);
            return List.copyOf(result);
        }
        private static String text(Entry entry) {
            return entry.key != null ? (String) entry.key : Double.toString(entry.number);
        }
    }
    Object value(Column column, Galaxy.Point point, Galaxy.Point reference) {
        return value(column, point, reference, favorites, roots);
    }
    private static Object value(Column column, Galaxy.Point point, Galaxy.Point reference,
                                Set<String> favorites, List<Path> roots) {
        return switch (column) {
            case FAVORITE -> favorites.contains(point.file().toString()) ? 1 : 0;
            case NAME -> point.name();
            case CATEGORY -> point.kind().label;
            case TYPE -> point.form() == null ? null : point.formLabel();
            case NOTE -> {
                if(point.pitch()==null || point.pitch().label().isBlank())yield null;
                Double measured=point.facts().get("note");
                int key=measured==null?-1:(int)Math.round(measured);
                yield key>=0 && key<=127 && key%12==point.pitch().root()
                        ? Pitch.ROOTS.get(key%12)+(key/12-2) : point.pitch().label();
            }
            case MODE -> point.pitch() == null || point.pitch().mode() == null ? null : point.pitch().mode().label;
            case LENGTH -> finite(duration(point));
            case BRIGHTNESS -> metric(point, MapLayout.Metric.BRIGHTNESS);
            case HARMONICITY -> metric(point, MapLayout.Metric.HARMONICITY);
            case NOISE -> metric(point, MapLayout.Metric.NOISE);
            case SIMILARITY -> similarity(point,reference);
            case PATH -> point.file().toString();
            case FOLDER -> point.file().getParent() == null ? "" : point.file().getParent().toString();
            case LIBRARY -> roots.stream().filter(point.file()::startsWith).max(Comparator.comparingInt(Path::getNameCount))
                    .map(p -> p.getFileName()==null?p.toString():p.getFileName().toString()).orElse(null);
            case PITCH_CLASS -> point.pitch() == null || point.pitch().root() < 0 ? null : Pitch.ROOTS.get(point.pitch().root());
            case SIZE -> point.facts().get("size");
            case MODIFIED -> point.facts().get("modified");
            case RATE -> point.facts().get("rate");
            case CHANNELS -> point.facts().get("channels");
            case BITS -> point.facts().get("bits");
            case PEAK -> point.facts().get("peak");
            case RMS -> point.facts().get("rms");
            case CREST -> point.facts().get("crest");
            case TEMPO -> { Double bpm = point.facts().get("bpm"); yield bpm == null || bpm <= 0 ? null : bpm; }
            case TEMPO_CONFIDENCE -> point.facts().get("bpm_confidence");
            case NOTE_CONFIDENCE -> point.facts().get("note_confidence");
            case EXTENSION -> extension(point).toUpperCase(Locale.ROOT);
            // These are populated lazily from measured file data, never from category/name guesses.
            default -> null;
        };
    }
    String display(Column column, Galaxy.Point point, Galaxy.Point reference) {
        Object value = value(column, point, reference);
        if (value == null) return "—";
        if (column == Column.FAVORITE) return ((Number)value).intValue() == 1 ? "★" : "☆";
        if (value instanceof Number number) return switch (column) {
            case LENGTH -> String.format(Locale.ROOT, "%.3f s", number.doubleValue());
            case BRIGHTNESS, HARMONICITY, NOISE -> Math.round(number.doubleValue() * 100) + "%";
            case SIMILARITY -> String.format(Locale.ROOT, "%.1f%%", number.doubleValue());
            case NOTE_CONFIDENCE, TEMPO_CONFIDENCE -> Math.round(number.doubleValue()*100)+"%";
            case PEAK, RMS -> String.format(Locale.ROOT,"%.1f dB",number.doubleValue());
            case SIZE -> String.format(Locale.ROOT,"%.1f MB",number.doubleValue()/1_000_000);
            case RATE -> String.format(Locale.ROOT,"%.1f kHz",number.doubleValue()/1000);
            case BITS, CHANNELS -> ""+number.intValue();
            case MODIFIED -> java.time.Instant.ofEpochSecond(number.longValue()).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString().replace('T',' ');
            default -> value.toString();
        };
        return value.toString();
    }
    private static Object metric(Galaxy.Point point, MapLayout.Metric metric) {
        return point.sound() == null ? null : finite(point.sound().metric(metric));
    }
    private static Double similarity(Galaxy.Point point,Galaxy.Point reference) {
        if(reference==null||point.sound()==null||reference.sound()==null)return null;
        double distance=point.sound().similarityDistance(reference.sound());
        // The metric is squared distance. This monotonic score is not a probability.
        return Double.isFinite(distance)?100/(1+10*Math.sqrt(Math.max(0,distance))):null;
    }
    private static Double finite(double value) { return Double.isFinite(value) ? value : null; }
    static String extension(Galaxy.Point point) {
        String name=point.name();int dot=name.lastIndexOf('.');
        String value=dot<0?"":name.substring(dot+1).toLowerCase(Locale.ROOT);
        return value.equals("aif")?"aiff":value;
    }
    static double duration(Galaxy.Point point) {
        if (point.facts().get("length") != null) return point.facts().get("length");
        return point.sound() == null ? Double.NaN : Math.pow(10, point.sound().metric(MapLayout.Metric.LENGTH) * 5 - 2);
    }
}
