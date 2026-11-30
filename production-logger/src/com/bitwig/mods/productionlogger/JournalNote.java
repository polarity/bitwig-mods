package com.bitwig.mods.productionlogger;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

record JournalNote(String text, JournalNote.Range range) {
    record Range(ProjectJournal.Line first, ProjectJournal.Line last) {
        boolean contains(long sequence) { return sequence >= first.sequence() && sequence <= last.sequence(); }

        String label() {
            return first.sequence() == last.sequence() ? "entry #" + first.sequence()
                    : "entries #" + first.sequence() + "–#" + last.sequence();
        }

        Map<String, Long> data() {
            return Map.of("start_sequence", first.sequence(), "end_sequence", last.sequence(),
                    "start_elapsed_ms", first.elapsed(), "end_elapsed_ms", last.elapsed());
        }
    }

    SessionFiles.Event event(long at, Instant addedAt) {
        var data = new LinkedHashMap<String, Object>();
        data.put("comment", text);
        if (range != null) data.put("range", range.data());
        if (addedAt != null) data.put("added_at", addedAt.toString());
        var lines = text.lines().toList();
        var details = new ArrayList<String>();
        if (addedAt != null) details.add("Added after recording at " + addedAt);
        details.addAll(lines.subList(1, lines.size()));
        String lead = range == null ? "Note" : "Note on " + range.label();
        return new SessionFiles.Event("session_comment", at, lead + ": " + lines.getFirst(), data, List.copyOf(details));
    }


}
