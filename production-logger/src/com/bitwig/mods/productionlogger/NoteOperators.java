package com.bitwig.mods.productionlogger;

import bitwig.obf.gum; // Recurrence encoding.
import bitwig.obf.pVr; // Native timeline event.
import bitwig.obf.tmE; // Note repeat velocity controls.

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.bitwig.mods.productionlogger.ProjectState.difference;
import static com.bitwig.mods.productionlogger.ProjectState.percent;

/** Operator settings stored on one note, including inactive settings. */
record NoteOperators(Chance chance, Repeats repeats, Occurrence occurrence, Recurrence recurrence) {
    record Chance(boolean enabled, double probability) {}
    record Repeats(boolean enabled, String mode, Integer rate, double curve, Double velocity_curve, Double velocity_end_offset) {
        String displayRate() { return rate == null ? "off" : mode.equals("division") ? "1/" + rate : rate.toString(); }
    }
    record Occurrence(boolean enabled, String condition) {}
    record Recurrence(boolean enabled, List<Boolean> steps) {
        String pattern() {
            var text = new StringBuilder();
            for (boolean step : steps) text.append(step ? '1' : '0');
            return text.toString();
        }
    }

    static NoteOperators read(pVr event) {
        int rate = event.neH();
        int encoded = event.fmw();
        int length = gum.byf(encoded);
        var steps = new ArrayList<Boolean>(length);
        for (int index = 0; index < length; index++) steps.add(length == 1 || gum.Gef(encoded, index));
        tmE note = event instanceof tmE velocity ? velocity : null;
        return new NoteOperators(new Chance(event.af(), event.kwH()),
                new Repeats(event.IvP(), rate == 0 ? "off" : rate > 0 ? "count" : "division",
                        rate == 0 ? null : Math.abs(rate) + 1, event.iFu(),
                        note == null ? null : note.scr(), note == null ? null : note.ymo()),
                new Occurrence(event.Hqm(), event.nhI().name().toLowerCase(Locale.ROOT)),
                new Recurrence(event.XUO(), List.copyOf(steps)));
    }

    void describeChanges(NoteOperators before, List<String> details) {
        if (before == null || equals(before)) return;
        difference(details, "Chance", before.chance.enabled, chance.enabled);
        difference(details, "Chance probability", percent(before.chance.probability), percent(chance.probability));
        difference(details, "Repeats", before.repeats.enabled, repeats.enabled);
        difference(details, "Repeat rate", before.repeats.displayRate(), repeats.displayRate());
        difference(details, "Repeat curve", before.repeats.curve, repeats.curve);
        difference(details, "Repeat velocity curve", before.repeats.velocity_curve, repeats.velocity_curve);
        difference(details, "Repeat velocity end offset", before.repeats.velocity_end_offset, repeats.velocity_end_offset);
        difference(details, "Occurrence", before.occurrence.enabled, occurrence.enabled);
        difference(details, "Occurrence condition", before.occurrence.condition.replace('_', ' '), occurrence.condition.replace('_', ' '));
        difference(details, "Recurrence", before.recurrence.enabled, recurrence.enabled);
        difference(details, "Recurrence steps", before.recurrence.pattern(), recurrence.pattern());
    }
}
