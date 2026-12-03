package com.bitwig.mods.recipelab;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import com.google.gson.GsonBuilder;

/** Versioned deterministic schedule; no randomness is drawn during native execution. */
record RandomFxPlan(long seed, double grid, List<Cut> cuts) {
    record Cut(double start, double end, String effect, Map<String,Double> settings) {}
    static RandomFxPlan create(Recipe recipe, String variation, double start, double end) {
        var fx = recipe.fx();
        var selected = fx.variations().stream().filter(v -> v.id().equals(variation)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Choose a known seeded variation."));
        double count = Math.ceil((end-start)/fx.grid());
        if (count < 1 || count > 128) throw new IllegalArgumentException("Random FX Cuts supports up to 128 cuts.");
        var random = new Random(selected.seed()); var cuts = new ArrayList<Cut>();
        for (int i=0;i<count;i++) {
            String effect = fx.pool().get(random.nextInt(fx.pool().size()));
            var values = new LinkedHashMap<String,Double>();
            switch(effect) {
                case "filter" -> values.put("cutoff_hz", Math.exp(Math.log(300)+random.nextDouble()*Math.log(8000.0/300)));
                case "reverb" -> { put(values,random,"MIX",.15,.45); put(values,random,"REVERB_TIME",.05,.25); put(values,random,"ROOM_SIZE",.2,.7); }
                case "chorus" -> { put(values,random,"MIX",.2,.6); put(values,random,"TIME",.1,.6); put(values,random,"MOD",.1,.5); put(values,random,"RATE",.2,.65); }
                case "bitcrusher" -> { put(values,random,"MIX",.2,.65); put(values,random,"NOISEFLOOR",.35,.65); put(values,random,"FREQUENCY",.25,.65); }
                case "flanger" -> { put(values,random,"MIX",.15,.5); put(values,random,"FEEDBACK",.05,.45); put(values,random,"TIME",.15,.6); put(values,random,"LFO_AMOUNT",.1,.4); put(values,random,"LFO_RATE",.2,.65); }
                default -> throw new IllegalArgumentException("Unknown FX pool member.");
            }
            cuts.add(new Cut(start+i*fx.grid(),Math.min(end,start+(i+1)*fx.grid()),effect,java.util.Collections.unmodifiableMap(values)));
        }
        return new RandomFxPlan(selected.seed(),fx.grid(),List.copyOf(cuts));
    }
    private static void put(Map<String,Double> values, Random random, String key, double lo, double hi) { values.put(key,lo+random.nextDouble()*(hi-lo)); }
    String json() { return new GsonBuilder().setPrettyPrinting().create().toJson(this); }
}
