package com.bitwig.mods.sampleclusters;

import java.util.Map;
import java.util.HashMap;

/** Compact measured descriptors from the index. This type has no host or JSON dependency. */
record SampleFacts(Map<String, Double> values, float[] waveform) {
    static final SampleFacts EMPTY = new SampleFacts(Map.of(), new float[0]);
    Double get(String key) { return values.get(key); }
    static SampleFacts decode(String encoded) {
        var values = new HashMap<String, Double>(); float[] waveform = new float[0];
        for (String token : encoded.split(";")) {
            int colon = token.indexOf('='); if (colon < 0) continue;
            String key = token.substring(0,colon), value = token.substring(colon+1);
            try {
                if (key.equals("wave")) {
                    String[] items = value.split(","); waveform = new float[items.length];
                    for(int i=0;i<items.length;i++) waveform[i]=Math.clamp(Float.parseFloat(items[i]),0,1);
                } else { double number=Double.parseDouble(value); if(Double.isFinite(number))values.put(key,number); }
            } catch (IllegalArgumentException ignored) { }
        }
        return new SampleFacts(Map.copyOf(values),waveform);
    }
}
