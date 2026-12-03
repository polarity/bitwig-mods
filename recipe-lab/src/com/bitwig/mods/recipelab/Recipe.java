package com.bitwig.mods.recipelab;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Set;
import java.util.ArrayList;

/** Versioned, data-only recipe contract. No code, shell commands or arbitrary operation names. */
record Recipe(String id, String name, String description, List<String> outputs,
              List<String> operations, String filter, double fromHz, double toHz,
              List<Pattern> patterns, String source, ReverseAudio.Settings tail, Recut recut, Fx fx, String preset) {
    record Step(double beat, double hz, boolean hold) {}
    record Pattern(String id, String name, double period, List<Step> steps) {}
    record Slice(int source, boolean reverse) {}
    record RecutPattern(String id, String name, List<Slice> slices) {}
    record Recut(double grid, double fadeMs, List<RecutPattern> patterns) {}
    record Variation(String id, String name, long seed) {}
    record Fx(double grid, List<String> pool, List<Variation> variations) {}
    static Recipe parse(String source) {
        JsonObject root = JsonParser.parseString(source).getAsJsonObject();
        keys(root, Set.of("schema", "id", "name", "description", "outputs", "steps"));
        if (!"recipe-lab/1".equals(root.get("schema").getAsString())) throw invalid("Unsupported schema.");
        String id = root.get("id").getAsString();
        if (!id.matches("[a-z][a-z0-9._-]{0,95}")) throw invalid("Invalid recipe ID.");
        String name = root.get("name").getAsString();
        if (name.isBlank() || name.length() > 80) throw invalid("Invalid recipe name.");
        var outputs = root.getAsJsonArray("outputs").asList().stream().map(e -> e.getAsString()).toList();
        if (outputs.isEmpty() || outputs.size() != Set.copyOf(outputs).size()
                || !Set.of("live", "in_place", "new_track").containsAll(outputs)) throw invalid("Invalid output modes.");
        var steps = root.getAsJsonArray("steps");
        if (steps.size() == 2 && "preset.load_owned".equals(steps.get(0).getAsJsonObject().get("op").getAsString())) {
            var load = steps.get(0).getAsJsonObject(); var scope = steps.get(1).getAsJsonObject();
            keys(load, Set.of("op", "preset", "accepts", "preserve_nested")); keys(scope, Set.of("op", "outside"));
            String preset = load.get("preset").getAsString();
            if (!outputs.equals(List.of("live", "in_place", "new_track")) || !"audio_fx".equals(load.get("accepts").getAsString())
                    || !load.get("preserve_nested").isJsonPrimitive() || !load.get("preserve_nested").getAsJsonPrimitive().isBoolean()
                    || !load.get("preserve_nested").getAsBoolean() || !"device.scope_to_range".equals(scope.get("op").getAsString())
                    || !"bypassed".equals(scope.get("outside").getAsString())) throw invalid("Unsupported FX preset contract.");
            if (!preset.equals("$parameters.preset")) PresetFiles.path(preset);
            return new Recipe(id,name,root.get("description").getAsString(),outputs,List.of("preset.load_owned","device.scope_to_range"),
                    "preset",0,0,List.of(),source,null,null,null,preset);
        }
        if (steps.size() == 2 && "fx.seeded_schedule".equals(steps.get(0).getAsJsonObject().get("op").getAsString())) {
            var schedule = steps.get(0).getAsJsonObject(); var scope = steps.get(1).getAsJsonObject();
            keys(schedule, Set.of("op", "grid_beats", "variations", "pool", "tail_policy")); keys(scope, Set.of("op", "outside"));
            double grid = schedule.get("grid_beats").getAsDouble();
            var pool = schedule.getAsJsonArray("pool").asList().stream().map(e -> e.getAsString()).toList();
            if (!outputs.equals(List.of("live", "in_place", "new_track")) || !Set.of(.125,.25,.5,1.0,2.0).contains(grid)
                    || pool.isEmpty() || pool.size() != Set.copyOf(pool).size()
                    || !Set.of("filter", "reverb", "chorus", "bitcrusher", "flanger").containsAll(pool)
                    || !"trim".equals(schedule.get("tail_policy").getAsString())
                    || !"device.scope_to_range".equals(scope.get("op").getAsString()) || !"bypassed".equals(scope.get("outside").getAsString()))
                throw invalid("Unsupported seeded FX schedule contract.");
            var variations = new ArrayList<Variation>(); var choices = new ArrayList<Pattern>(); var ids = new java.util.HashSet<String>();
            var definitions = schedule.getAsJsonArray("variations");
            if (definitions.isEmpty() || definitions.size() > 32) throw invalid("Provide 1 to 32 seeded variations.");
            for (var item : definitions) {
                var v = item.getAsJsonObject(); keys(v, Set.of("id", "name", "seed"));
                String key = v.get("id").getAsString(), title = v.get("name").getAsString(); double seed = v.get("seed").getAsDouble();
                if (!key.matches("[a-z][a-z0-9_-]{0,63}") || !ids.add(key) || title.isBlank() || title.length() > 64
                        || !Double.isFinite(seed) || seed != Math.rint(seed) || Math.abs(seed) > 2147483647)
                    throw invalid("Seed must be an explicit signed 32-bit integer; variation IDs must be unique.");
                variations.add(new Variation(key,title,(long)seed)); choices.add(new Pattern(key,title,grid,List.of()));
            }
            return new Recipe(id,name,root.get("description").getAsString(),outputs,List.of("fx.seeded_schedule","device.scope_to_range"),
                    "seeded_fx",0,0,List.copyOf(choices),source,null,null,new Fx(grid,List.copyOf(pool),List.copyOf(variations)),null);
        }
        if (steps.size() == 2) {
            if (!outputs.equals(List.of("in_place", "new_track"))) throw invalid("Drum Recut supports In Place and New Track.");
            var cut = steps.get(0).getAsJsonObject(); var place = steps.get(1).getAsJsonObject();
            keys(cut, Set.of("op", "grid_beats", "fade_ms", "patterns")); keys(place, Set.of("op", "placement"));
            if (!"audio.recut".equals(cut.get("op").getAsString()) || !"audio.place".equals(place.get("op").getAsString())
                    || !"selection".equals(place.get("placement").getAsString())) throw invalid("Unsupported recut operation contract.");
            double grid = cut.get("grid_beats").getAsDouble(), fade = cut.get("fade_ms").getAsDouble();
            if (!Set.of(.125, .25, .5, 1.0).contains(grid) || !Double.isFinite(fade) || fade < 0 || fade > 10)
                throw invalid("Recut grid must be 0.125, 0.25, 0.5 or 1 beat; fade must be 0 to 10 ms.");
            var definitions = cut.getAsJsonArray("patterns");
            if (definitions.isEmpty() || definitions.size() > 32) throw invalid("Provide 1 to 32 recut patterns.");
            var ids = new java.util.HashSet<String>(); var recuts = new ArrayList<RecutPattern>(); var choices = new ArrayList<Pattern>();
            for (var entry : definitions) {
                var pattern = entry.getAsJsonObject(); keys(pattern, Set.of("id", "name", "slices"));
                String key = pattern.get("id").getAsString(), title = pattern.get("name").getAsString();
                var values = pattern.getAsJsonArray("slices");
                if (!key.matches("[a-z][a-z0-9_-]{0,63}") || !ids.add(key) || title.isBlank() || title.length() > 64
                        || values.isEmpty() || values.size() > 64) throw invalid("Invalid recut pattern.");
                var slices = new ArrayList<Slice>();
                for (var value : values) {
                    var slice = value.getAsJsonObject(); keys(slice, Set.of("source", "reverse"));
                    double index = slice.get("source").getAsDouble();
                    if (!Double.isFinite(index) || index != Math.rint(index) || index < -1 || index >= values.size()
                            || !slice.get("reverse").isJsonPrimitive() || !slice.get("reverse").getAsJsonPrimitive().isBoolean())
                        throw invalid("Slice source must be a whole slot index or -1 for a rest; reverse must be boolean.");
                    boolean reverse = slice.get("reverse").getAsBoolean();
                    if (index == -1 && reverse) throw invalid("A rest cannot be reversed.");
                    slices.add(new Slice((int) index, reverse));
                }
                recuts.add(new RecutPattern(key, title, List.copyOf(slices)));
                choices.add(new Pattern(key, title, grid * slices.size(), List.of()));
            }
            return new Recipe(id, name, root.get("description").getAsString(), outputs, List.of("audio.recut", "audio.place"),
                    "recut", 0, 0, List.copyOf(choices), source, null, new Recut(grid, fade, List.copyOf(recuts)), null, null);
        }
        if (steps.size() == 4) {
            if (!outputs.equals(List.of("new_track"))) throw invalid("Reverse Reverb supports New Track only.");
            var capture = steps.get(0).getAsJsonObject();
            var reverb = steps.get(1).getAsJsonObject();
            var analysis = steps.get(2).getAsJsonObject();
            var place = steps.get(3).getAsJsonObject();
            keys(capture, Set.of("op", "tap"));
            keys(reverb, Set.of("op", "device", "wet_percent"));
            keys(analysis, Set.of("op", "window_ms", "hop_ms", "rms_db", "peak_db", "hold_ms", "margin_ms", "max_tail_seconds"));
            keys(place, Set.of("op", "anchor", "fade_ms"));
            if (!"source.capture".equals(capture.get("op").getAsString()) || !"post_fader".equals(capture.get("tap").getAsString())
                    || !"device.insert_owned".equals(reverb.get("op").getAsString()) || !"stock.reverb".equals(reverb.get("device").getAsString())
                    || reverb.get("wet_percent").getAsDouble() != 100 || !"audio.tail.analyze".equals(analysis.get("op").getAsString())
                    || !"audio.reverse_place".equals(place.get("op").getAsString()) || !"before_selection".equals(place.get("anchor").getAsString()))
                throw invalid("Unsupported reverse reverb contract.");
            var tail = new ReverseAudio.Settings(analysis.get("window_ms").getAsDouble(), analysis.get("hop_ms").getAsDouble(),
                    analysis.get("rms_db").getAsDouble(), analysis.get("peak_db").getAsDouble(), analysis.get("hold_ms").getAsDouble(),
                    analysis.get("margin_ms").getAsDouble(), analysis.get("max_tail_seconds").getAsDouble(), place.get("fade_ms").getAsDouble());
            return new Recipe(id, name, root.get("description").getAsString(), outputs,
                    steps.asList().stream().map(e -> e.getAsJsonObject().get("op").getAsString()).toList(), "reverb", 0, 0, List.of(), source, tail, null, null, null);
        }
        if (steps.size() != 3) throw invalid("This executor requires three filter recipe steps.");
        JsonObject insert = steps.get(0).getAsJsonObject(), sweep = steps.get(1).getAsJsonObject(), scope = steps.get(2).getAsJsonObject();
        keys(insert, Set.of("op", "device", "filter"));
        keys(scope, Set.of("op", "outside"));
        var operations = steps.asList().stream().map(e -> e.getAsJsonObject().get("op").getAsString()).toList();
        String filter = insert.get("filter").getAsString();
        boolean rhythm = "svf_lowpass".equals(filter);
        if (!Set.of("svf_bandpass", "svf_lowpass").contains(filter)
                || !operations.equals(List.of("device.insert_owned", rhythm ? "pattern.automate" : "parameter.automate", "device.scope_to_range"))
                || !"stock.filter_plus".equals(insert.get("device").getAsString())
                || !"bypassed".equals(scope.get("outside").getAsString())) throw invalid("Unsupported operation contract.");
        double from, to;
        var patterns = new ArrayList<Pattern>();
        if (rhythm) {
            keys(sweep, Set.of("op", "patterns", "reset_hz"));
            to = hz(sweep.get("reset_hz").getAsDouble());
            var definitions = sweep.getAsJsonArray("patterns");
            if (definitions.isEmpty() || definitions.size() > 32) throw invalid("Provide 1 to 32 patterns.");
            var ids = new java.util.HashSet<String>();
            for (var entry : definitions) {
                var pattern = entry.getAsJsonObject();
                keys(pattern, Set.of("id", "name", "period_beats", "steps"));
                String patternId = pattern.get("id").getAsString(), title = pattern.get("name").getAsString();
                double period = pattern.get("period_beats").getAsDouble();
                if (!patternId.matches("[a-z][a-z0-9_-]{0,63}") || !ids.add(patternId)
                        || title.isBlank() || title.length() > 64 || !Double.isFinite(period) || period < 0.125 || period > 64)
                    throw invalid("Invalid pattern identity or musical period.");
                var knots = new ArrayList<Step>();
                double previous = -1;
                var values = pattern.getAsJsonArray("steps");
                if (values.isEmpty() || values.size() > 512) throw invalid("Provide 1 to 512 pattern steps.");
                for (var value : values) {
                    var step = value.getAsJsonObject();
                    keys(step, Set.of("beat", "hz", "hold"));
                    double beat = step.get("beat").getAsDouble();
                    if (!Double.isFinite(beat) || beat <= previous || beat < 0 || beat >= period || knots.isEmpty() && beat != 0)
                        throw invalid("Pattern steps must start at zero and increase within their period.");
                    if (!step.get("hold").isJsonPrimitive() || !step.get("hold").getAsJsonPrimitive().isBoolean())
                        throw invalid("Pattern hold must be a boolean.");
                    knots.add(new Step(beat, hz(step.get("hz").getAsDouble()), step.get("hold").getAsBoolean()));
                    previous = beat;
                }
                patterns.add(new Pattern(patternId, title, period, List.copyOf(knots)));
            }
            from = patterns.getFirst().steps().getFirst().hz();
        } else {
            keys(sweep, Set.of("op", "from_hz", "to_hz", "curve"));
            if (!"log_frequency".equals(sweep.get("curve").getAsString())) throw invalid("Unsupported sweep curve.");
            from = hz(sweep.get("from_hz").getAsDouble()); to = hz(sweep.get("to_hz").getAsDouble());
        }
        return new Recipe(id, name, root.get("description").getAsString(), outputs, operations, filter,
                from, to, List.copyOf(patterns), source, null, null, null, null);
    }

    private static double hz(double value) {
        if (!Double.isFinite(value) || value < 20 || value > 20000) throw invalid("Cutoff must be between 20 and 20000 Hz.");
        return value;
    }

    private static void keys(JsonObject object, Set<String> allowed) {
        if (!allowed.equals(object.keySet())) throw invalid("Missing or unknown recipe fields.");
    }
    private static IllegalArgumentException invalid(String message) { return new IllegalArgumentException(message); }
}
