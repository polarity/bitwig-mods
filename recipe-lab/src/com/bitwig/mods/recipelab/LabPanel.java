package com.bitwig.mods.recipelab;

import bitwig.obf.SZB; // Native graphics color.
import bitwig.obf.aCZ; // Project view.
import bitwig.obf.dLg; // Mouse release.
import bitwig.obf.dLn; // Wheel gesture.
import bitwig.obf.drf; // UI queue.
import bitwig.obf.dsB; // Display-frame subscription.
import bitwig.obf.dtt; // Mouse gesture.
import bitwig.obf.dwF; // Native widget.
import bitwig.obf.doV; // Native container with panel painting initialization.
import bitwig.obf.eqv; // Modifier keys.
import bitwig.obf.eqw; // Mouse button.
import bml.api.Bml;
import com.bitwig.base.geom.uXa;
import com.bitwig.graphics.iiG;
import com.bitwig.graphics.ijY;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Native sidebar only. Host Arranger, transport and device editor remain Bitwig's own widgets. */
final class LabPanel extends doV {
    private static final Bml.Mod MOD = Bml.mod("recipe-lab");
    private static final SZB INK = SZB.beI("#100F17"), SURFACE = SZB.beI("#24212E"),
            TEXT = SZB.beI("#F3EFF7"), MUTED = SZB.beI("#A29AAA"),
            PINK = SZB.beI("#FF57BB"), LIME = SZB.beI("#D4FF5A");
    private static final String[] NAMES = {"Sweep", "Reverse Reverb", "Low Pass Rhythm", "Drum Recut", "Random FX Cuts", "Apply Preset"};
    private static final String[] DESCRIPTIONS = {"", "Reversed wet tail on a new track.", "Beat-synced filter patterns.",
            "Grid slices, rearranged into a break.", "Seeded effect cuts over a passage.", "Apply a nested local FX preset."};
    private record Button(double x, double y, double w, double h, Runnable action) {
        boolean contains(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }
    private record Loaded(int index, Recipe recipe, String error) {}
    private final aCZ window;
    private final NativeSelection selection = new NativeSelection();
    private final RecipeExecutor executor = new RecipeExecutor();
    private final List<Button> buttons = new ArrayList<>();
    private dsB frames;
    private boolean subscribing;
    private long refreshed;
    private NativeSelection.Source source;
    private String context = "Select an Arranger clip or time range.";
    private String message = "Development build / host validation pending";
    private Recipe recipe;
    private CompletableFuture<Loaded> loading;
    private int selected;
    private String mode = "live";
    private boolean showSource;
    private boolean showPatterns;
    private boolean showReport;
    private String patternId;
    private boolean running;
    private java.nio.file.Path presetPath;
    private boolean choosingPreset;
    private boolean wheelSeen;
    private double scroll;
    private String selectionFailure;

    private LabPanel(aCZ window) { this.window = window; }
    static LabPanel create(aCZ window) {
        var panel = new LabPanel(window);
        panel.qye(); panel.I_(); panel.reload();
        return panel;
    }
    @Override public uXa mM_() { return uXa.beI(); }
    @Override public uXa nk_() { return uXa.Gef(); }
    @Override public dwF neH() { return this; }

    private void reload() {
        if (loading != null) return;
        recipe = null;
        executor.lastReport = null;
        int index = selected;
        if (!implemented(index)) return;
        String filename = index == 0 ? "sweep.json" : index == 1 ? "reverse-reverb.json" : index == 2 ? "low-pass-rhythm.json" : index == 3 ? "drum-recut.json" : index == 4 ? "random-fx-cuts.json" : "apply-preset.json";
        loading = RecipeWorkers.supply(() -> {
            try {
                var file = MOD.resource("recipes").resolve(filename);
                if (!Files.isRegularFile(file) || Files.size(file) > 65536) return new Loaded(index, null, "Recipe is missing or exceeds 64 KiB: " + filename);
                Recipe value = Recipe.parse(Files.readString(file, StandardCharsets.UTF_8));
                if (!value.id().equals(index == 0 ? "polarity.sweep" : index == 1 ? "polarity.reverse-reverb" : index == 2 ? "polarity.rhythm" : index == 3 ? "polarity.recut" : index == 4 ? "polarity.random" : "polarity.preset"))
                    throw new IllegalArgumentException("Recipe identity does not match its library entry.");
                return new Loaded(index, value, null);
            } catch (Exception failure) { return new Loaded(index, null, "Invalid recipe: " + failure.getMessage()); }
        });
        OCx();
    }

    private void startFrames() {
        if (frames != null || subscribing) return;
        subscribing = true;
        drf.EO().asyncExec(() -> {
            subscribing = false;
            if (frames == null && TUb()) frames = dsB.beI(frame -> {
                if (TUb()) refresh(); else stopFrames();
            }, this);
        });
    }
    private void stopFrames() {
        if (frames != null) { frames.beI(); frames = null; }
        // A hidden panel must not keep a closed project reachable through its last source.
        // The next visible frame reads the selection again immediately.
        source = null; refreshed = 0;
    }
    @Override public void iz_() { stopFrames(); super.iz_(); }

    private void refresh() {
        long now = System.nanoTime();
        if (now - refreshed < 120_000_000) return;
        refreshed = now;
        // Poll the selection, but repaint only when something visible changed.
        boolean changed = false;
        NativeSelection.Source previousSource = source;
        String previousContext = context;
        if (loading != null && loading.isDone()) {
            changed = true;
            Loaded loaded = loading.join(); loading = null;
            if (loaded.index() == selected) {
                recipe = loaded.recipe();
                if(recipe != null && recipe.preset() != null && !recipe.preset().equals("$parameters.preset")) presetPath=PresetFiles.path(recipe.preset());
                if (recipe != null && !recipe.outputs().contains(mode)) mode = recipe.outputs().getFirst();
                if (recipe != null && recipe.patterns().stream().noneMatch(p -> p.id().equals(patternId)))
                    patternId = recipe.patterns().isEmpty() ? null : recipe.patterns().getFirst().id();
                message = loaded.error() == null ? recipe.name() + (recipe.recut() != null ? " / In Place and New Track available" : recipe.tail() != null ? " / New Track / original kept" : " / Live, In Place and New Track available") : loaded.error();
            } else reload();
        }
        try { source = selection.read(window); context = source.label(); selectionFailure = null; }
        catch (IllegalArgumentException failure) { source = null; context = failure.getMessage(); }
        catch (RuntimeException | LinkageError | AssertionError failure) {
            source = null; context = "Selection adapter unavailable for this context.";
            String signature = failure.getClass().getName() + ":" + failure.getMessage();
            if (!signature.equals(selectionFailure)) MOD.log("Could not read the source selection", failure);
            selectionFailure = signature;
        }
        if (changed || !java.util.Objects.equals(previousSource, source) || !java.util.Objects.equals(previousContext, context)) OCx();
    }

    @Override public void beI(ijY g) {
        startFrames();
        var font = kJ_().beI(fxI(), this);
        g.ZRB();
        try {
            g.beI(font); buttons.clear();
            box(g, 0, 0, rtK(), cBV(), INK);
            double pad = wGt(rtK() < wGt(360) ? 16 : 32), width = Math.max(0, rtK() - 2 * pad);
            if (width <= 0) return;
            if (showSource || showReport) { drawSource(g, font, pad, width); return; }
            if (showPatterns) { drawPatterns(g, font, pad, width); return; }
            text(g, font, pad, 40, "RECIPE LAB", PINK, width);
            text(g, font, pad, 64, "CONTEXT-AWARE PRODUCTION", MUTED, width);
            box(g, pad, sy(96), width, wGt(96), SURFACE);
            text(g, font, pad + wGt(16), 120, source == null ? "NO SOURCE" : source.kind(), LIME, width - wGt(32));
            text(g, font, pad + wGt(16), 144, context, TEXT, width - wGt(32));
            String range = source == null ? "Arranger / one source track" : String.format(Locale.ROOT,
                    "Beats %.3f - %.3f / %.3f beats", source.range().start(), source.range().end(), source.range().end() - source.range().start());
            text(g, font, pad + wGt(16), 176, range, MUTED, width - wGt(32));
            text(g, font, pad, 216, "RECIPES / 06", MUTED, width);
            for (int i = 0; i < NAMES.length; i++) {
                int index = i;
                button(g, font, pad, 224 + i * 48, width, 40,
                        NAMES[i] + (implemented(i) ? "" : "  /  PLANNED"), selected == i ? PINK : SURFACE,
                        running ? null : () -> { selected = index; recipe = null; patternId = null; mode = index == 1 ? "new_track" : index == 3 ? "in_place" : "live"; message = ""; reload(); OCx(); });
            }
            text(g, font, pad, 552, recipe != null ? recipe.name() : NAMES[selected], TEXT, width);
            if (recipe != null && recipe.preset() != null) {
                button(g,font,pad,584,width,24,presetPath==null?"Choose local native FX preset...":presetPath.getFileName()+" / Choose...",SURFACE,
                        running || choosingPreset ? null : this::choosePreset);
            } else if (recipe != null && !recipe.patterns().isEmpty()) {
                var pattern = chosenPattern();
                button(g, font, pad, 584, width, 24, (recipe.fx() != null ? "Variation / " : "Pattern / ") + pattern.name() + " / Choose...", SURFACE,
                        running ? null : () -> { showPatterns = true; scroll = 0; OCx(); });
            } else if (recipe != null && recipe.tail() != null) {
                button(g, font, pad, 584, width, 24, executor.lastReport == null ? "Tail / " + recipe.tail().maxTailSeconds() + " s budget" : "Tail analysis / View report...", SURFACE,
                        executor.lastReport == null ? null : () -> { showReport = true; scroll = 0; OCx(); });
            } else text(g, font, pad, 584, implemented(selected) ? recipe == null ? "Loading recipe..." : String.format(Locale.ROOT,
                    "SVF bandpass / %.0f Hz to %.0f Hz", recipe.fromHz(), recipe.toHz()) : DESCRIPTIONS[selected], MUTED, width);
            double half = (width - wGt(8)) / 2;
            button(g, font, pad, 616, half, 40, recipe != null && recipe.fx() != null ? "Schedule / JSON" : "View steps / JSON", SURFACE, () -> { showSource = true; scroll = 0; OCx(); });
            button(g, font, pad + half + wGt(8), 616, half, 40, loading == null ? "Reload recipe" : "Loading...", SURFACE,
                    loading == null && !running && implemented(selected) ? this::reload : null);
            text(g, font, pad, 680, "OUTPUT MODE", MUTED, width);
            List<String> modes = recipe != null ? recipe.outputs() : selected == 1 ? List.of("new_track") : selected == 3 ? List.of("in_place", "new_track") : List.of("live", "in_place", "new_track");
            double gap = wGt(8), mw = (width - gap * (modes.size() - 1)) / modes.size();
            for (int i = 0; i < modes.size(); i++) {
                String value = modes.get(i);
                String label = value.equals("live") ? "Live" : value.equals("in_place") ? "In Place" : "New Track";
                button(g, font, pad + i * (mw + gap), 696, mw, 40, label, mode.equals(value) ? LIME : SURFACE,
                        running ? null : () -> { mode = value; message = ""; OCx(); });
            }
            boolean available = implemented(selected) && recipe != null;
            text(g, font, pad, 768, available ? recipe.preset() != null ? mode.equals("live") ? "Nested native FX / bypassed outside selection." : mode.equals("in_place") ? "Print owned preset / remove container / keep track FX." : "Print post-fader / mute original selection." : recipe.recut() != null ? mode.equals("in_place") ? "Recut pre-FX audio / keep track processing once." : "Recut post-fader audio / mute original selection." : recipe.tail() != null ? "Wet reversed lead-in / original source kept." : recipe.fx() != null ? mode.equals("live") ? "Seeded FX + automation / -6 dB headroom." : mode.equals("in_place") ? "Print owned FX / remove container / keep track FX." : "Print post-fader / mute original selection." : mode.equals("live") ? "Editable Filter+ and Arranger automation." : mode.equals("in_place") ? "Print selection / remove recipe FX / keep track FX." : "Print to new track / mute original selection." : "Planned / not available in this build.", TEXT, width);
            button(g, font, pad, 800, width, 48, running ? "APPLYING RECIPE..." : available ? recipe.preset()!=null ? "GO / APPLY PRESET" : "GO / APPLY " + recipe.name().toUpperCase(Locale.ROOT) : "NOT AVAILABLE YET", LIME,
                    !running && !choosingPreset && available && source != null && (recipe.preset()==null || presetPath!=null) ? this::run : null);
            text(g, font, pad, 872, message.isBlank() ? "Printed modes verify WAV before replacing clips" : message, MUTED, width);
        } finally { g.jTs(); }
    }

    private void drawSource(ijY g, iiG font, double x, double width) {
        String content = viewedContent();
        if (content == null) content = "No report available.";
        String[] lines=content.split("\n");
        var page=TextPages.at(scroll,lines.length,wGt(24),cBV()-wGt(192));
        double saved=page.offset(); scroll=0;
        button(g,font,x,24,width,40,"Back to Recipe Lab",SURFACE,() -> {showSource=false;showReport=false;scroll=0;OCx();});
        double half=(width-wGt(8))/2;
        button(g,font,x,72,half,32,"Previous page",SURFACE,saved>0 ? () -> {scroll=page.previous();OCx();} : null);
        button(g,font,x+half+wGt(8),72,half,32,"Next page",SURFACE,saved<page.maximum() ? () -> {scroll=page.next();OCx();} : null);
        text(g,font,x,136,showReport?"WAV / TAIL REPORT":"RECIPE / DATA CONTRACT",PINK,width);
        scroll=saved;
        int first=page.firstLine();
        double local=page.remainder();
        for(int i=first;i<lines.length;i++) {
            double y=wGt(176)+(i-first)*wGt(24)-local;
            if(y>cBV())break;
            if(y>=wGt(160))g.beI(x,y,fit(font,lines[i],width),TEXT);
        }
    }

    private String viewedContent() {
        return showReport ? executor.lastReport : recipe != null
                ? ((recipe.fx() != null || recipe.preset() != null) && executor.lastReport != null ? executor.lastReport + "\nRECIPE\n" : "") + recipe.source()
                : "This recipe is planned or unavailable.\nNo operations are executed.";
    }

    private static boolean implemented(int index) { return index >= 0 && index <= 5; }
    private Recipe.Pattern chosenPattern() {
        return recipe.patterns().stream().filter(p -> p.id().equals(patternId)).findFirst().orElse(recipe.patterns().getFirst());
    }
    private void drawPatterns(ijY g, iiG font, double x, double width) {
        button(g, font, x, 24, width, 40, "Back to Recipe Lab", SURFACE, () -> { showPatterns = false; scroll = 0; OCx(); });
        text(g, font, x, 104, recipe.fx() != null ? "CHOOSE A STORED SEED" : recipe.recut() == null ? "CHOOSE A CUTOFF PATTERN" : "CHOOSE A RECUT PATTERN", PINK, width);
        int row = 0;
        for (var pattern : recipe.patterns()) {
            button(g, font, x, 128 + row++ * 48, width, 40, pattern.name(), pattern.id().equals(patternId) ? LIME : SURFACE,
                    () -> { patternId = pattern.id(); showPatterns = false; scroll = 0; message = pattern.name() + (recipe.fx() != null ? " / deterministic FX choices" : " / repeats in musical beats"); OCx(); });
        }
        text(g, font, x, 144 + row * 48, recipe.fx() != null ? "Grid " + recipe.fx().grid() + " beats / same seed, same choices." : recipe.recut() == null ? "Repeats from selection start; last cycle is clipped." : "Grid " + recipe.recut().grid() + " beats / select complete pattern cycles.", MUTED, width);
    }

    private void choosePreset() {
        choosingPreset=true; message="Choose a native FX preset without media or plug-ins..."; OCx();
        RecipeWorkers.dedicated("recipe-preset-chooser", () -> {
            try { return PresetPicker.choose(presetPath); }
            catch(Exception failure){ throw new java.util.concurrent.CompletionException(failure); }
        }).whenComplete((path,failure) -> drf.EO().asyncExec(() -> {
            choosingPreset=false;
            if(failure!=null)message=RunStatus.failure(failure);
            else if(path!=null){presetPath=path;message="Preset selected / checked on Go before edits.";}
            else message="Preset selection cancelled.";
            OCx();
        }));
    }

    private void run() {
        try {
            // Capture and validate on click, never execute a stale draw-frame snapshot.
            NativeSelection.Source captured = selection.read(window);
            running = true;
            String name = recipe.name();
            boolean recut = recipe.recut() != null;
            boolean fx = recipe.fx() != null || recipe.preset() != null;
            message = "Applying " + name + " to the captured range...";
            executor.execute(recipe, captured, mode, patternId, presetPath, () -> window.cdX() == captured.project(), progress -> drf.EO().asyncExec(() -> { message = progress; OCx(); })).whenComplete((done, failure) -> drf.EO().asyncExec(() -> {
                running = false;
                if (failure == null) message = name + (recut ? " applied / one native Undo step" : " applied / native Undo uses multiple steps");
                else {
                    message = RunStatus.failure(failure, recut, fx);
                    if (RunStatus.unwrap(failure) instanceof java.util.concurrent.CancellationException)
                        MOD.log(name + " cancelled; original clips kept.");
                    else MOD.log(name + " stopped", failure);
                }
                OCx();
            }));
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            running = false;
            message = RunStatus.failure(failure);
            MOD.log("Recipe stopped", failure);
        }
        OCx();
    }

    private double sy(double y) { return wGt((long) y) - scroll; }
    private void text(ijY g, iiG font, double x, double y, String value, SZB color, double width) {
        if (sy(y) < 0 || sy(y) > cBV()) return;
        g.beI(x, sy(y), fit(font, value, width), color);
    }
    private static String fit(iiG font, String text, double width) {
        if (text == null || width <= 0) return "";
        if (font.beI(text).BBg() <= width) return text;
        String suffix = "...";
        if (font.beI(suffix).BBg() > width) return "";
        int low = 0, high = text.codePointCount(0, text.length());
        while (low + 1 < high) {
            int middle = (low + high) / 2;
            if (font.beI(text.substring(0, text.offsetByCodePoints(0, middle)) + suffix).BBg() <= width) low = middle;
            else high = middle;
        }
        return text.substring(0, text.offsetByCodePoints(0, low)) + suffix;
    }
    private static void box(ijY g, double x, double y, double w, double h, SZB color) { g.Gef(x, y, w, h); g.sCA(color); g.scr(); }
    private void button(ijY g, iiG font, double x, double y, double w, double h, String label, SZB color, Runnable action) {
        double top = sy(y), height = wGt((long) h);
        box(g, x, top, w, height, action == null ? SURFACE : color);
        SZB foreground = action == null ? MUTED : color == LIME || color == PINK ? INK : TEXT;
        String fitted = fit(font, label, w - wGt(16));
        g.beI(x + (w - font.beI(fitted).BBg()) / 2, top + (height + font.beI().beI()) / 2 - 1, fitted, foreground);
        if (action != null && top >= 0 && top + height <= cBV()) buttons.add(new Button(x, top, w, height, action));
    }
    @Override public dtt Gef(eqw mouse, double x, double y, eqv modifiers, int clicks) {
        if (mouse != eqw.beI) return null;
        for (Button button : List.copyOf(buttons)) if (button.contains(x, y)) return new dtt() {
            @Override public void beI(dLg release) {
                super.beI(release);
                if (button.contains(release.wLf(), release.dvk())) button.action().run();
            }
            @Override public boolean jD_() { return true; }
        };
        return null;
    }
    @Override public void beI(dLn gesture) {
        if(!wheelSeen){wheelSeen=true;MOD.log("Panel wheel received / dy="+gesture.BZt());}
        String viewed = showReport || showSource ? viewedContent() : null;
        double content = wGt(viewed != null ? 180 + viewed.split("\n").length * 24 : 896);
        scroll = Math.max(0, Math.min(Math.max(0, content - cBV()), scroll - gesture.BZt()));
        OCx();
    }
}

