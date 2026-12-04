package com.bitwig.mods.sampleclusters;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/** Role-based selection uses only audio classifications and explicit corrections. */
final class SamplePack {
    enum Mode { GENERATE, SIMILAR, RANDOM }
    record Role(String label, Filters.Category category, int note, boolean tonal) { }
    static final List<Role> ROLES = List.of(
            new Role("Kick", Filters.Category.KICKS, 36, false),
            new Role("Snare", Filters.Category.SNARES, 37, false),
            new Role("Clap", Filters.Category.CLAPS, 38, false),
            new Role("Closed hat", Filters.Category.HATS, 39, false),
            new Role("Open hat", Filters.Category.HATS, 40, false),
            new Role("Perc", Filters.Category.PERCUSSION, 41, false),
            new Role("Bass", Filters.Category.BASS, -1, true),
            new Role("Lead", Filters.Category.LEADS, -1, true),
            new Role("Pad / Texture", Filters.Category.PADS, -1, true),
            new Role("FX", Filters.Category.FX, -1, false));
    static final int[] BALANCED = {1, 1, 1, 1, 1, 3, 1, 2, 1, 2};
    static final class Recipe {
        int[] counts = BALANCED.clone();
        Path source;
        Galaxy.Form form = Galaxy.Form.ONE_SHOT;
        Integer root;
        String extension = "";
        boolean avoidDuplicates = true;
        Recipe copy() {
            var next = new Recipe(); next.counts = counts.clone(); next.source = source;
            next.form = form; next.root = root; next.extension = extension; next.avoidDuplicates = avoidDuplicates;
            return next;
        }
    }
    static final class Slot {
        final Role role;
        final int ordinal, note;
        Galaxy.Point point;
        boolean keep;
        String reason = "Generate a pack";
        Slot(Role role, int ordinal, int note) { this.role = role; this.ordinal = ordinal; this.note = note; }
        String label() { return role.label + (ordinal > 0 ? " " + (ordinal + 1) : ""); }
    }
    Recipe recipe = new Recipe();
    final List<Slot> slots = new ArrayList<>();
    int revision;
    SamplePack() { reconcile(); }
    void reconcile() {
        var previous = List.copyOf(slots);
        int[] keptCounts=new int[ROLES.size()];
        for(var slot:previous) if(slot.keep) {
            int role=ROLES.indexOf(slot.role);
            keptCounts[role]=Math.max(keptCounts[role],slot.ordinal+1);
            recipe.counts[role]=Math.max(recipe.counts[role],slot.ordinal+1);
        }
        slots.clear(); int note = 36;
        for (int r = 0; r < ROLES.size(); r++) {
            if(ROLES.get(r).note>=0) {
                int reserved=0;
                for(int later=r+1;later<ROLES.size();later++)if(ROLES.get(later).note>=0)reserved+=keptCounts[later];
                recipe.counts[r]=Math.min(recipe.counts[r],Math.max(0,128-note-reserved));
            }
            for (int i = 0; i < recipe.counts[r]; i++) {
            Role role = ROLES.get(r); int ordinal = i;
            var slot = previous.stream().filter(s -> s.role == role && s.ordinal == ordinal).findFirst()
                    .orElse(new Slot(role, i, role.note < 0 ? -1 : note));
            // Pad mapping is reconstructed from the recipe and stays fixed between generation modes.
            if (slot.note != (role.note < 0 ? -1 : note)) {
                var moved = new Slot(role, i, role.note < 0 ? -1 : note); moved.point = slot.point; moved.keep = slot.keep; slot = moved;
            }
            slots.add(slot); if (role.note >= 0) note++;
            }
        }
    }
    void generate(List<Galaxy.Point> library, Mode mode, Random random) {
        reconcile(); var used = new HashSet<Path>();
        for (var slot : slots) if (slot.keep && slot.point != null) used.add(slot.point.file());
        for (var slot : slots) {
            if (slot.keep) continue;
            var candidates = library.stream().filter(p -> eligible(slot, p)).toList();
            if (recipe.avoidDuplicates) {
                var unique = candidates.stream().filter(p -> !used.contains(p.file())).toList();
                if (!unique.isEmpty()) candidates = unique;
            }
            if (candidates.isEmpty()) { slot.point = null; slot.reason = "No " + slot.role.label + ": loosen source, type or tonal filters"; continue; }
            Galaxy.Point old = slot.point;
            var alternatives = candidates.stream().filter(p -> old == null || !p.file().equals(old.file())).toList();
            if (!alternatives.isEmpty()) candidates = alternatives;
            if (mode == Mode.SIMILAR && old != null && old.sound() != null) {
                Galaxy.Point anchor = old;
                slot.point = candidates.stream().filter(p -> p.sound() != null)
                        .filter(p -> Double.isFinite(p.sound().similarityDistance(anchor.sound())))
                        .min(java.util.Comparator.comparingDouble(p -> p.sound().similarityDistance(anchor.sound()))).orElse(null);
                if (slot.point == null) slot.reason = "No compatible analysis: rescan or use Randomize";
            } else slot.point = candidates.get(random.nextInt(candidates.size()));
            if (slot.point != null) { used.add(slot.point.file()); slot.reason = ""; }
        }
        revision++;
    }
    private boolean eligible(Slot slot, Galaxy.Point point) {
        return slot.role.category.matches(point.kind())
                && (recipe.source == null || point.file().startsWith(recipe.source))
                && (recipe.form == null || point.form() == recipe.form)
                && (!slot.role.tonal || recipe.root == null || point.pitch() != null && point.pitch().root() == recipe.root)
                && (recipe.extension.isEmpty() || SampleColumns.extension(point).equals(recipe.extension));
    }
}
