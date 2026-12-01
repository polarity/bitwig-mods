package com.bitwig.mods.productionlogger;

import java.util.Map;

interface RecordedEdit {
    String kind();
    String summary();
    Map<String, Object> data();

    default Object gesture() { return null; }
    default RecordedEdit through(RecordedEdit latest) { return latest; }
    default boolean changed() { return true; }

    default Map<String, Object> historyEntry() {
        var entry = data();
        entry.put("type", kind());
        entry.put("summary", summary());
        return entry;
    }
}
