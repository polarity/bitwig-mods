package com.bitwig.mods.sampleclusters;

import bitwig.obf.SZB; // color
import bitwig.obf.dAW; // native checkbox
import bitwig.obf.dBz; // native button
import bitwig.obf.dKo; // native file-drag gesture
import bitwig.obf.dLg; // pointer released
import bitwig.obf.dLj; // pointer left
import bitwig.obf.dLk; // pointer dragged
import bitwig.obf.dLl; // mouse wheel event
import bitwig.obf.dXM; // widget container
import bitwig.obf.drf; // UI event queue
import bitwig.obf.dtt; // pointer gesture
import bitwig.obf.dty; // mouse wheel gesture
import bitwig.obf.dUr; // native field frame
import bitwig.obf.edN; // text editor
import bitwig.obf.eem; // text model binding
import bitwig.obf.epK; // native drag payload
import bitwig.obf.eqv; // pointer modifiers
import bitwig.obf.eqw; // pointer button
import bitwig.obf.lIU; // observable checkbox value
import bitwig.obf.xEo; // observable text
import bitwig.obf.zfc; // native field appearance
import bml.browser.IndexHit;
import bml.browser.Panel;
import com.bitwig.base.geom.Dr3;
import com.bitwig.base.geom.uXa;
import com.bitwig.graphics.iiG;
import com.bitwig.graphics.ijY;
import com.bitwig.windowing_system.VcC; // pointer cursor
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class SampleMap extends dXM {
    Runnable expandAction = () -> {};
    boolean expanded;
    private static final int MAX_DOTS = 1_600;
    private static final int HISTORY_SIZE = 5;
    private static final long TRAIL_NANOS = TimeUnit.SECONDS.toNanos(8);
    private static final String SCRUBBING = "scrubbing";
    private static final SZB BACKGROUND = SZB.beI(24, 27, 30);
    private static final SZB MAP = SZB.beI(30, 34, 38);
    private static final SZB LINE = SZB.beI(51, 60, 67);
    private static final SZB INPUT_BORDER = SZB.beI(92, 102, 110);
    private static final SZB TEXT = SZB.beI(232, 235, 236);
    private static final SZB MUTED = SZB.beI(171, 178, 184);
    private static final SZB INDEXED = SZB.beI(155, 181, 190);
    private static final SZB WARNING = SZB.beI(227, 165, 94);
    private static final SZB[] PALETTE = {
            SZB.beI(184, 144, 105), SZB.beI(173, 139, 110), SZB.beI(169, 157, 112),
            SZB.beI(133, 164, 129), SZB.beI(112, 154, 174), SZB.beI(151, 143, 175),
            SZB.beI(166, 135, 161), SZB.beI(155, 184, 175), SZB.beI(181, 145, 164),
            SZB.beI(119, 157, 140), SZB.beI(173, 132, 152), INDEXED, SZB.beI(180, 145, 113)
    };

    private static SZB color(Galaxy.Kind kind) {
        if (kind.ordinal() < PALETTE.length) return PALETTE[kind.ordinal()];
        if (Filters.Category.CYMBALS.matches(kind)) return PALETTE[Galaxy.Kind.CYMBAL.ordinal()];
        if (Filters.Category.DRUMS.matches(kind)) return PALETTE[Galaxy.Kind.PERCUSSION.ordinal()];
        if (Filters.Category.FX.matches(kind)) return PALETTE[Galaxy.Kind.FX.ordinal()];
        return PALETTE[Galaxy.Kind.LEAD.ordinal()];
    }

    private final Panel panel;
    private final SampleLibrary library;
    private final Galaxy demo;
    private List<Marker> dots = List.of();
    private final List<Visit> history = new ArrayList<>(HISTORY_SIZE);
    private final List<FilterButton> historyButtons = new ArrayList<>(HISTORY_SIZE);
    private final HashMap<Path, Galaxy.Point> trailPositions = new HashMap<>();
    private final dBz foldersButton, rescanButton, pauseScanButton, resumeScanButton, zoomOutButton, zoomInButton, fitButton;
    private final FilterButton similarButton, stopButton, correctButton;
    private final FilterButton cloudButton, characterButton, lengthButton, xAxisButton, yAxisButton;
    private final CorrectionBar correctionBar;
    private final dBz clearButton;
    private final lIU scrubbing;
    private final dAW scrubbingCheckbox;
    private final xEo query = new xEo("");
    private final edN searchField;
    private final edN searchEditor;
    private final FilterBar filterBar;
    private final ScheduledThreadPoolExecutor searchWorker = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().daemon(true).name("sample-clusters-search").factory());
    private SampleLibrary.State index;
    private Galaxy libraryGalaxy;
    private Galaxy sourceGalaxy;
    private Galaxy projectedSource;
    private MapLayout projectedLayout;
    private MapLayout layout = MapLayout.CHARACTER;
    private Galaxy galaxy = Galaxy.EMPTY;
    private Galaxy.Point reference;
    private Galaxy.Point pinned;
    private Galaxy.View viewBeforeSimilar = Galaxy.View.FIT;
    private Galaxy.View similarRegion = Galaxy.View.FIT;
    private ScheduledFuture<?> pendingSearch;
    private ScheduledFuture<?> pendingTooltip;
    private int searchRevision;
    private int matches;
    private boolean searching;
    private Galaxy.View view = Galaxy.View.FIT;
    private Projection displayed;
    private boolean refreshQueued;
    private boolean disposed;
    private boolean trailQueued;
    private boolean previewRequested;
    private Galaxy.Point hovered;
    private Galaxy.Point tooltipCandidate, tooltipPoint;
    private double tooltipX=Double.NaN, tooltipY=Double.NaN;
    private int tooltipRevision;
    private Galaxy.Point selected;
    private String selectionText = "";
    private final SampleUi ui;

    private record Projection(Galaxy galaxy, Galaxy.View view, long width, long height, long unit) {}
    private record Marker(Galaxy.Point point, long x, long y) {}
    private record Visit(Galaxy.Point point, long playedAt) {}
    private record SearchRow(long x, long y, long width, long height, long clearX, long clearWidth) {}
    private record WaveBounds(long x,long y,long width,long height) {
        boolean contains(double px,double py){return px>=x&&px<x+width&&py>=y&&py<y+height;}
    }

    SampleMap(Panel panel, Path demoPath, SampleLibrary library) {
        this.panel = panel;
        this.library = library;
        vNR();
        VsA();
        I_();
        scrubbingCheckbox = dAW.PJ3("Scrubbing");
        scrubbingCheckbox.tWW("Hold Shift to scrub temporarily");
        scrubbing = scrubbingCheckbox.vce();
        scrubbing.setBoolValue(Boolean.TRUE.equals(panel.state().get(SCRUBBING)));
        scrubbing.addListener(event -> {
            panel.state().put(SCRUBBING, scrubbing.getBoolValue());
            hovered = null;
        });
        IvP(scrubbingCheckbox);
        demo = new Galaxy(List.of("Kick 1", "Kick 2", "Kick 3", "Snare 1", "Snare 2", "Snare 3",
                "Hat 1", "Hat 2", "Hat 3", "Cymbal 1", "Cymbal 2", "Bass 1", "Bass 2", "Bass 3",
                "Lead 1", "Lead 2", "Pad 1", "Pad 2", "FX 1", "FX 2").stream()
                .map(name -> Galaxy.indexed(demoPath.resolve(name + ".wav"), .5)).toList());
        foldersButton = button("Folders…", library::editFolders);
        rescanButton = button("Rescan", library::rescan);
        pauseScanButton = button("Pause", library::pause);
        resumeScanButton = button("Resume", library::resume);
        var editor = edN.beI(new eem(query));
        searchEditor=editor;
        editor.a_(zfc.beI());
        editor.Gef(zfc.beI());
        searchField = editor;
        IvP(searchField);
        similarButton = filterButton("Find similar", this::toggleSimilar);
        stopButton = filterButton("Stop", this::stopPreview);
        correctButton = filterButton("Correct sample", this::toggleCorrection);
        clearButton = button("Clear", this::clearSearch);
        searchWorker.setRemoveOnCancelPolicy(true);
        query.addListener(event -> requestSearch());
        zoomOutButton = button("−", () -> changeView(view.zoom(.5, .5, .5)));
        zoomInButton = button("+", () -> changeView(view.zoom(.5, .5, 2)));
        fitButton = button("Fit", () -> changeView(Galaxy.View.FIT));
        filterBar = new FilterBar();
        correctionBar = new CorrectionBar();
        restoreLayout();
        cloudButton = filterButton("Sound cloud", () -> changeLayout(MapLayout.CLOUD));
        characterButton = filterButton("Character", () -> changeLayout(MapLayout.CHARACTER));
        lengthButton = filterButton("Length", () -> changeLayout(MapLayout.ENVELOPE));
        xAxisButton = filterButton("", () -> changeLayout(new MapLayout(false, layout.x().next(), layout.y())));
        yAxisButton = filterButton("", () -> changeLayout(new MapLayout(false, layout.x(), layout.y().next())));
        cloudButton.tWW("Acoustic similarity projected to two dimensions. Axes have no fixed units.");
        characterButton.tWW("X: dark to bright. Y: low to high noisiness. Colors show categories.");
        lengthButton.tWW("X: dark to bright. Y: short to long, logarithmic from 10 ms to 1000 s.");
        updateLayoutButtons();
        for (int i = 0; i < HISTORY_SIZE; i++) {
            int position = i;
            historyButtons.add(filterButton("", () -> revisit(position)));
        }
        ui = new SampleUi();
        panel.searchField(editor);
        Runnable unsubscribe = library.listen(this::updateIndex);
        panel.onDispose(() -> {
            disposed = true;
            if (previewRequested) panel.stopPreview();
            searchWorker.shutdownNow();
            unsubscribe.run();
        });
    }

    private dBz button(String caption, Runnable action) {
        var widget = dBz.beI(caption, action);
        IvP(widget);
        return widget;
    }

    private void updateIndex(SampleLibrary.State state) {
        boolean controlsChanged = index == null || state.busy() != index.busy()
                || state.snapshot() != index.snapshot() || state.progress() != index.progress()
                || !state.status().equals(index.status());
        index = state;
        var snapshot = state.snapshot();
        Galaxy next = snapshot.folders().isEmpty() ? demo : snapshot.galaxy();
        if (controlsChanged) {
            foldersButton.Jej().setBoolValue(!state.busy());
            rescanButton.Jej().setBoolValue(!state.busy() && !snapshot.resumable() && library.scanActionEnabled());
            pauseScanButton.Jej().setBoolValue(state.busy() && library.scanActionEnabled());
            resumeScanButton.Jej().setBoolValue(!state.busy() && snapshot.resumable());
        }
        if (sourceGalaxy != next) {
            if (previewRequested) stopPreview();
            selected = null;
            if (reference != null) {
                var anchor = next.find(reference.file());
                if (anchor == null) leaveSimilar();
                else reference = anchor.place(anchor.kind(), reference.x(), reference.y());
            }
            if (pinned != null) {
                pinned = next.find(pinned.file());
                if (pinned == null && correctionBar.open) {
                    correctionBar.open = false;
                    iL_();
                }
            }
            selectionText = "";
            sourceGalaxy = next;
            requestSearch();
        }
        updateCorrectionControls();
        OCx();
    }

    private void toggleSimilar() {
        if (reference == null) {
            if (pinned != null) {
                var visible = galaxy.find(pinned.file());
                findSimilar(visible == null ? pinned : visible);
            }
        } else {
            leaveSimilar();
            requestSearch();
        }
    }

    private void leaveSimilar() {
        if (reference == null) return;
        ui.columns.exitSimilar();
        reference = null;
        changeView(viewBeforeSimilar);
    }

    private void pin(Galaxy.Point point) {
        if (correctionBar.open && !point.file().equals(pinned.file())) {
            correctionBar.open = false;
            iL_();
        }
        pinned = point;
        updateSearchControls();
        OCx();
    }

    private void findSimilar(Galaxy.Point point) {
        if (point.sound() == null || point.equals(reference)) return;
        if (reference == null) { viewBeforeSimilar = view; ui.columns.enterSimilar(); }
        reference = point;
        similarRegion = view;
        requestSearch();
    }

    private void clearSearch() {
        filterBar.clear();
        leaveSimilar();
        if (query.f_().isEmpty()) requestSearch();
        else query.setValue("");
    }

    private void requestSearch() {
        if (disposed || sourceGalaxy == null) return;
        String text = query.f_().strip();
        Galaxy original = sourceGalaxy;
        MapLayout requestedLayout = layout;
        Galaxy ready = projectedSource == original && requestedLayout.equals(projectedLayout) ? libraryGalaxy : null;
        Galaxy.Point anchor = reference;
        Galaxy.View region = similarRegion;
        Filters filters = filterBar.value();
        int revision = ++searchRevision;
        if (pendingSearch != null) pendingSearch.cancel(false);
        updateSearchControls();
        if (ready != null && text.isEmpty() && anchor == null && filters.count() == 0) {
            finishSearch(new Galaxy.Search(ready, ready.size()));
            return;
        }
        searching = true;
        OCx();
        pendingSearch = searchWorker.schedule(() -> {
            Galaxy base = ready == null ? original.layout(requestedLayout) : ready;
            var positionedAnchor = anchor == null ? null : requestedLayout.cloud() ? anchor : base.find(anchor.file());
            Galaxy.Search result = base.search(text, positionedAnchor, filters, region, requestedLayout.cloud());
            drf.EO().asyncExec(() -> {
                if (!disposed && searchRevision == revision) {
                    libraryGalaxy = base;
                    projectedSource = original;
                    projectedLayout = requestedLayout;
                    if (pinned != null) pinned = base.find(pinned.file());
                    reference = positionedAnchor;
                    finishSearch(result);
                }
            });
        }, 120, TimeUnit.MILLISECONDS);
    }

    private void restoreLayout() {
        try {
            Object stored = panel.state().get("map-layout");
            if (stored instanceof String value) {
                String[] parts = value.split(":");
                if (parts.length == 3) layout = new MapLayout(Boolean.parseBoolean(parts[0]),
                        MapLayout.Metric.valueOf(parts[1]), MapLayout.Metric.valueOf(parts[2]));
            }
        } catch (IllegalArgumentException ignored) {
            layout = MapLayout.CHARACTER;
        }
    }

    private void changeLayout(MapLayout next) {
        if (next.equals(layout)) return;
        leaveSimilar();
        layout = next;
        panel.state().put("map-layout", next.cloud() + ":" + next.x().name() + ":" + next.y().name());
        selected = null;
        hovered = null;
        displayed = null;
        dots = List.of();
        galaxy = Galaxy.EMPTY;
        trailPositions.clear();
        view = Galaxy.View.FIT;
        updateLayoutButtons();
        iL_();
        requestSearch();
    }

    private void updateLayoutButtons() {
        cloudButton.caption("Sound cloud", layout.cloud());
        characterButton.caption("Character", layout.equals(MapLayout.CHARACTER));
        lengthButton.caption("Length", layout.equals(MapLayout.ENVELOPE));
        xAxisButton.caption("X: " + layout.x().label + " ›", false);
        yAxisButton.caption("Y: " + layout.y().label + " ›", false);
        xAxisButton.tWW("Click to change X. " + layout.x().describe() + ". Unknown: right rail.");
        yAxisButton.tWW("Click to change Y. " + layout.y().describe() + ". Higher values are above. Unknown: bottom rail.");
    }

    private void finishSearch(Galaxy.Search result) {
        searching = false;
        galaxy = result.map();
        ui.refreshRows();
        matches = result.matches();
        hovered = null;
        resolveHistory();
        queueRefresh();
        OCx();
    }

    private void updateSearchControls() {
        similarButton.caption(reference == null ? "Find similar" : "Exit similar", reference != null);
        similarButton.tWW(reference != null ? "Return to the previous map view"
                : pinned == null ? "Click a dot to set the reference" : "Find sounds similar to " + pinned.name());
        similarButton.Jej().setBoolValue(reference != null || pinned != null && pinned.sound() != null);
        clearButton.Jej().setBoolValue(reference != null || !query.f_().isEmpty() || filterBar.value().count() > 0);
        stopButton.Jej().setBoolValue(previewRequested);
        updateCorrectionControls();
    }

    private void updateCorrectionControls() {
        boolean available = index != null && !index.busy() && pinned != null && pinned.sound() != null;
        correctButton.caption(correctionBar.open ? "Cancel correction" : "Correct sample", correctionBar.open);
        correctButton.Jej().setBoolValue(available);
        correctButton.tWW(pinned == null ? "Click a dot to select a sample"
                : pinned.name() + " · " + pinned.kind().label);
        correctionBar.save.Jej().setBoolValue(available && !correctionBar.draft.equals(correctionBar.initial));
    }

    private void toggleCorrection() {
        if (pinned == null || pinned.sound() == null || index == null || index.busy()) return;
        ui.overlay = null;
        correctionBar.open = !correctionBar.open;
        if (correctionBar.open) {
            var feedback = index.snapshot().feedback().getOrDefault(pinned.file(), SampleFeedback.AUTO);
            correctionBar.initial = feedback;
            correctionBar.draft = feedback;
            correctionBar.picker = null;
            filterBar.expanded = false;
            filterBar.picker = null;
            filterBar.updateCaptions();
        }
        correctionBar.update();
    }

    private void saveCorrection() {
        if (pinned == null || pinned.sound() == null || index.busy() || !correctionBar.open) return;
        correctionBar.open = false;
        iL_();
        library.correctSample(pinned.file(), correctionBar.draft);
    }

    @Override public uXa iI_() { return new uXa(wGt(260L), wGt(400L)); }
    @Override public uXa mM_() { return new uXa(0, 0); }
    @Override public uXa nk_() { return new uXa(Long.MAX_VALUE, Long.MAX_VALUE); }
    @Override public boolean iP_() { return true; }
    @Override public boolean iE_() { return true; }
    @Override public boolean Gef(bitwig.obf.eqr event) {
        if (ui != null && ui.overlay != null && (event.MgQ() == 27 || event.BBg().toString().toLowerCase(java.util.Locale.ROOT).contains("escape"))) {
            ui.overlay=null; ui.changed(); return true;
        }
        return super.Gef(event);
    }

    @Override
    public void iL_() {
        if (index == null) return;
        if (ui != null) { ui.layout(); queueRefresh(); return; }
        long gap = wGt(5L), buttonHeight = wGt(22L);
        long checkboxWidth = Math.min(wGt(112L), mapWidth() / 2);
        scrubbingCheckbox.beI(padding() + mapWidth() - checkboxWidth, wGt(4L), checkboxWidth, buttonHeight);
        long half = Math.max(0, (mapWidth() - gap) / 2);
        foldersButton.beI(padding(), wGt(30L), half, buttonHeight);
        var scanControl = index.busy() ? pauseScanButton : index.snapshot().resumable() ? resumeScanButton : rescanButton;
        for (var widget : List.of(rescanButton, pauseScanButton, resumeScanButton))
            widget.beI(0, 0, 0, 0);
        scanControl.beI(padding() + half + gap, wGt(30L), half, buttonHeight);
        var search = searchRow();
        long inset = wGt(5L);
        searchField.beI(search.x + inset, search.y + inset, Math.max(0, search.width - 2 * inset),
                search.height - inset - wGt(1L));
        clearButton.beI(search.clearX, search.y, search.clearWidth, search.height);
        long width = Math.min(wGt(33L), mapWidth() / 8);
        long y = Math.max(0, cBV() - wGt(101L));
        zoomOutButton.beI(padding(), y, width, buttonHeight);
        zoomInButton.beI(padding() + width + gap, y, width, buttonHeight);
        fitButton.beI(padding() + 2 * (width + gap), y, width, buttonHeight);
        filterBar.layout(padding() + 3 * (width + gap), y, buttonHeight, gap);
        long auditionY = y + wGt(26L);
        long stopWidth = Math.min(wGt(44L), mapWidth() / 4);
        long similarWidth = Math.min(wGt(91L), mapWidth() / 2);
        long correctWidth = Math.min(wGt(116L), mapWidth() / 3);
        long right = padding() + mapWidth();
        stopButton.beI(right - stopWidth, auditionY, stopWidth, buttonHeight);
        similarButton.beI(right - stopWidth - gap - similarWidth, auditionY, similarWidth, buttonHeight);
        correctButton.beI(right - stopWidth - similarWidth - 2 * gap - correctWidth, auditionY,
                correctWidth, buttonHeight);
        correctionBar.layout(y - filterBar.height(), buttonHeight, gap);
        long third = Math.max(0, (mapWidth() - 2 * gap) / 3);
        cloudButton.beI(padding(), wGt(151L), third, buttonHeight);
        characterButton.beI(padding() + third + gap, wGt(151L), third, buttonHeight);
        lengthButton.beI(padding() + 2 * (third + gap), wGt(151L), mapWidth() - 2 * (third + gap), buttonHeight);
        xAxisButton.beI(padding(), wGt(177L), layout.cloud() ? 0 : half, layout.cloud() ? 0 : buttonHeight);
        yAxisButton.beI(padding() + half + gap, wGt(177L), layout.cloud() ? 0 : half, layout.cloud() ? 0 : buttonHeight);
        layoutHistory(y + wGt(52L), buttonHeight, gap);
        queueRefresh();
    }

    private SearchRow searchRow() {
        if (ui != null) return ui.searchRow();
        long gap = wGt(5L);
        long label = Math.min(wGt(45L), mapWidth() / 4);
        long action = Math.min(wGt(55L), mapWidth() / 4);
        long input = Math.max(0, mapWidth() - label - action - gap);
        long x = padding() + label;
        return new SearchRow(x, wGt(57L), input, wGt(22L), x + input + gap, action);
    }

    private void layoutHistory(long y, long buttonHeight, long gap) {
        // Audition also requests layout when history grows; the new shell paints its own history.
        if (ui != null) {
            for (var button : historyButtons) button.beI(0, 0, 0, 0);
            return;
        }
        long free = Math.max(0, mapWidth() - (HISTORY_SIZE - 1) * gap);
        for (int i = 0; i < HISTORY_SIZE; i++) {
            var historyButton = historyButtons.get(i);
            long start = free * i / HISTORY_SIZE;
            if (i < history.size()) {
                historyButton.beI(padding() + start + i * gap, y, free * (i + 1) / HISTORY_SIZE - start, buttonHeight);
            } else {
                historyButton.beI(0, 0, 0, 0);
            }
        }
    }

    private void queueRefresh() {
        if (refreshQueued || disposed) return;
        refreshQueued = true;
        drf.EO().asyncExec(() -> {
            refreshQueued = false;
            if (!disposed) refreshDots();
        });
    }

    private void refreshDots() {
        long width = mapWidth(), height = mapHeight(), spacing = Math.max(1, wGt(15L));
        var projection = new Projection(galaxy, view, width, height, spacing);
        if (projection.equals(displayed)) return;
        displayed = projection;
        int budget = Math.clamp((width / spacing) * (height / spacing), 32, MAX_DOTS);
        long separation = Math.max(1, wGt(view.span() == 1 ? 5L : 7L));
        var points = width == 0 || height == 0 || galaxy == null
                ? List.<Galaxy.Point>of() : galaxy.visible(view, budget + budget / 2);
        var visible = new ArrayList<Marker>(budget);
        var placed = new DotGrid(separation);
        if (reference != null) addMarker(visible, placed, reference, width, height);
        var current = selected == null ? null : trailPositions.get(selected.file());
        if (current != null) addMarker(visible, placed, current, width, height);
        for (var point : points) {
            addMarker(visible, placed, point, width, height);
            if (visible.size() == budget) break;
        }
        dots = visible;
        zoomOutButton.Jej().setBoolValue(view.span() < 1);
        fitButton.Jej().setBoolValue(view.span() < 1);
        zoomInButton.Jej().setBoolValue(!visible.isEmpty() && view.zoom(.5, .5, 2).span() < view.span());
        OCx();
    }

    private void addMarker(List<Marker> visible, DotGrid placed, Galaxy.Point point, long width, long height) {
        long x = padding() + Math.round((point.x() - view.x()) * width / view.span());
        long y = mapTop() + Math.round((point.y() - view.y()) * height / view.span());
        if (insideMap(x, y) && !placed.overlaps(x, y)) {
            var marker = new Marker(point, x, y);
            visible.add(marker);
            placed.add(marker);
        }
    }

    /** Spatial hash with one separation per cell: a conflicting dot is always in a neighbouring cell. */
    private static final class DotGrid {
        private final long cell;
        private final HashMap<Long, List<Marker>> cells = new HashMap<>();

        DotGrid(long separation) { cell = separation; }

        boolean overlaps(long x, long y) {
            long column = Math.floorDiv(x, cell), row = Math.floorDiv(y, cell);
            for (long dx = -1; dx <= 1; dx++) for (long dy = -1; dy <= 1; dy++) {
                var dots = cells.get(key(column + dx, row + dy));
                if (dots == null) continue;
                for (var dot : dots) if (Math.abs(dot.x - x) < cell && Math.abs(dot.y - y) < cell) return true;
            }
            return false;
        }

        void add(Marker marker) {
            cells.computeIfAbsent(key(Math.floorDiv(marker.x, cell), Math.floorDiv(marker.y, cell)),
                    ignored -> new ArrayList<>(2)).add(marker);
        }

        private static long key(long column, long row) { return column << 32 ^ (row & 0xffffffffL); }
    }

    private void changeView(Galaxy.View next) {
        if (next.equals(view)) return;
        clearTooltip();
        view = next;
        queueRefresh();
    }

    @Override public dty beI(double x, double y, Dr3 axis, eqv mods) { return wheel(x, y, axis); }
    @Override public dty Gef(double x, double y, Dr3 axis, eqv mods) { return wheel(x, y, axis); }

    private dty wheel(double x, double y, Dr3 axis) {
        if (ui != null && ui.handlesWheel(x, y)) return ui.wheel();
        if (axis != Dr3.Gef || !insideMap(x, y) || galaxy.isEmpty()) return null;
        return new dty(this) {
            @Override public void beI(dLl event) {
                int steps = event.beI();
                double x = event.wLf(), y = event.dvk();
                if (steps == 0 || !insideMap(x, y)) return;
                double factor = Math.pow(1.28, -Math.clamp(steps, -6, 6));
                changeView(view.zoom((x - padding()) / mapWidth(), (y - mapTop()) / mapHeight(), factor));
            }
        };
    }

    // Bitwig checks the primary gesture before its fallback gesture on mouse-down.
    @Override public dtt beI(eqw button, double x, double y, eqv mods, int clicks) {
        var gesture = mapGesture(button, x, y, mods);
        return gesture != null ? gesture : super.beI(button, x, y, mods, clicks);
    }

    @Override public dtt Gef(eqw button, double x, double y, eqv mods, int clicks) {
        var gesture = mapGesture(button, x, y, mods);
        return gesture != null ? gesture : super.Gef(button, x, y, mods, clicks);
    }

    private dtt mapGesture(eqw button, double x, double y, eqv mods) {
        updateTooltip(x,y);
        if(ui!=null&&correctionBar.open&&y>=ui.playerTop()-correctionBar.height()&&y<ui.playerTop())return null;
        if (ui != null) {
            var handled = ui.gesture(button, x, y, mods);
            if (handled != null) return handled;
            if (!ui.page.equals("Map") || ui.overlay != null) return null;
        }
        if (!insideMap(x, y)) return null;
        if (button == eqw.sCA) return panGesture(x, y); // right button
        if (button != eqw.beI) return null;
        if (mods.sCA()) { // Control
            Marker target = nearest(x, y, wGt(21L));
            return new dtt() {
                @Override public void beI(dLg event) {
                    if (target != null && isClick(event, x, y)) {
                        pin(target.point);
                        findSimilar(target.point);
                    }
                    super.beI(event);
                }
            };
        }
        Marker target = nearest(x, y, wGt(12L));
        if (target != null) return new dKo() {
            @Override public boolean jQ_() { return false; }

            @Override public VcC Gef(double pointerX, double pointerY, eqv modifiers) {
                hover(pointerX, pointerY, modifiers);
                return super.Gef(pointerX, pointerY, modifiers);
            }

            @Override public void beI(dLg event) {
                if (!XnJ() && isClick(event, x, y)) {
                    pin(target.point);
                    if (!scrubbingActive(event.ymo()) || hovered != target.point || !previewRequested) {
                        audition(target.point);
                    }
                }
                super.beI(event);
            }

            @Override public void beI(epK dragEvent) {
                var point = target.point;
                var hit = new IndexHit(point.file().toFile(), point.name(), "samples");
                if (panel.dragLibraryItems(List.of(hit), dragEvent)) stopPreview();
                else selectionText = "Drag unavailable";
                OCx();
            }
        };
        return new dtt() {
            @Override public VcC Gef(double pointerX, double pointerY, eqv modifiers) {
                hover(pointerX, pointerY, modifiers);
                return super.Gef(pointerX, pointerY, modifiers);
            }
        };
    }

    private dtt panGesture(double x, double y) {
        var origin = view;
        double width = mapWidth(), height = mapHeight();
        return new dtt() {
            @Override public String sCA(double pointerX, double pointerY, eqv modifiers) {
                return "Pan map";
            }

            @Override public void beI(dLk move) {
                changeView(origin.pan((x - move.wLf()) / width, (y - move.dvk()) / height));
            }
            @Override public boolean jD_() { return true; }
        };
    }

    @Override public void beI(dLj event) {
        super.beI(event);
        hovered = null;
        clearTooltip();
    }

    private boolean isClick(dLg event, double x, double y) {
        return Math.hypot(event.wLf() - x, event.dvk() - y) < wGt(5L);
    }

    private boolean scrubbingActive(eqv modifiers) {
        return scrubbing.getBoolValue() || modifiers.beI(); // Shift
    }

    private void hover(double x, double y, eqv modifiers) {
        updateTooltip(x,y);
        if (!scrubbingActive(modifiers)) {
            hovered = null;
            return;
        }
        if (disposed || !insideMap(x, y) || displayed == null
                || displayed.galaxy != galaxy || !displayed.view.equals(view)) return;
        Marker marker = nearest(x, y, wGt(21L));
        Galaxy.Point next = marker == null ? null : marker.point;
        if (next == hovered) return;
        hovered = next;
        if (next != null) audition(next);
    }

    private void clearTooltip() {
        tooltipRevision++;
        if(pendingTooltip!=null){pendingTooltip.cancel(false);pendingTooltip=null;}
        tooltipCandidate=null; tooltipX=Double.NaN; tooltipY=Double.NaN;
        if(tooltipPoint!=null){tooltipPoint=null;OCx();}
    }

    private void updateTooltip(double x,double y) {
        if(disposed || ui==null || !ui.page.equals("Map") || ui.overlay!=null || !insideMap(x,y)) {
            clearTooltip(); return;
        }
        if(x==tooltipX && y==tooltipY)return;
        clearTooltip(); tooltipX=x; tooltipY=y;
        var marker=nearest(x,y,wGt(12L));
        if(marker==null)return;
        tooltipCandidate=marker.point;
        int revision=tooltipRevision;
        pendingTooltip=searchWorker.schedule(()->drf.EO().asyncExec(()->{
            if(!disposed && revision==tooltipRevision && tooltipCandidate!=null
                    && ui.page.equals("Map") && ui.overlay==null) {
                tooltipPoint=tooltipCandidate; OCx();
            }
        }),1500,TimeUnit.MILLISECONDS);
    }

    private Marker nearest(double x, double y, long radius) {
        Marker best = null;
        double closest = (double) radius * radius;
        for (var marker : dots) {
            double dx = marker.x - x, dy = marker.y - y;
            double distance = dx * dx + dy * dy;
            if (distance < closest) {
                closest = distance;
                best = marker;
            }
        }
        return best;
    }

    private void audition(Galaxy.Point point) {
        if (previewRequested && (selected == null || !selected.file().equals(point.file()))) {
            previewRequested = !panel.stopPreview();
        }
        selected = point;
        if (ui != null) ui.loadAudio(point);
        String label = point.kind().label + " · " + (point.form() == null ? "" : point.formLabel() + " · ");
        if (point.pitch() != null && !point.pitch().label().isEmpty()) label += point.pitch().label() + " · ";
        boolean started = PreviewHooks.preview(panel, point.file().toFile());
        previewRequested |= started;
        selectionText = (started ? label : "Preview unavailable · ") + point.name();
        int previousSize = history.size();
        history.removeIf(visit -> visit.point.file().equals(point.file()));
        history.addFirst(new Visit(point, System.nanoTime()));
        if (history.size() > HISTORY_SIZE) trailPositions.remove(history.removeLast().point.file());
        trailPositions.put(point.file(), point);
        for (int i = 0; i < history.size(); i++) {
            var item = history.get(i).point;
            var button = historyButtons.get(i);
            button.caption(item.name(), i == 0);
            button.tWW(item.name());
        }
        if (previousSize != history.size()) {
            layoutHistory(Math.max(0, cBV() - wGt(101L)) + wGt(52L), wGt(22L), wGt(5L));
        }
        updateSearchControls();
        scheduleTrail();
        OCx();
    }

    private void stopPreview() {
        if (panel.stopPreview()) previewRequested = false;
        else selectionText = "Could not stop preview";
        updateSearchControls();
        OCx();
    }

    private void resolveHistory() {
        trailPositions.clear();
        for (var visit : history) {
            Path file = visit.point.file();
            var point = galaxy.find(file);
            if (point != null) trailPositions.put(file, point);
        }
    }

    private void revisit(int position) {
        if (position >= history.size()) return;
        Path file = history.get(position).point.file();
        var target = trailPositions.get(file);
        if (target == null) {
            target = libraryGalaxy.find(file);
            if (target == null) {
                selectionText = "Sample no longer indexed";
                OCx();
                return;
            }
            clearSearch();
        }
        changeView(view.centerOn(target));
        audition(target);
    }

    private void scheduleTrail() {
        if (trailQueued || disposed || history.isEmpty()) return;
        trailQueued = true;
        searchWorker.schedule(() -> drf.EO().asyncExec(() -> {
            trailQueued = false;
            if (disposed) return;
            OCx();
            if (System.nanoTime() - history.getFirst().playedAt < TRAIL_NANOS) scheduleTrail();
        }), 120, TimeUnit.MILLISECONDS);
    }

    private void paintHistory(ijY graphics) {
        if (displayed == null || displayed.galaxy != galaxy) return;
        var frame = displayed.view;
        long now = System.nanoTime();
        Galaxy.Point previous=null;
        int rank=history.size();
        for (var visit : history.reversed()) {
            rank--;
            var point = trailPositions.get(visit.point.file());
            if (point == null) {previous=null;continue;}
            double x = padding() + (point.x() - frame.x()) * displayed.width / frame.span();
            double y = mapTop() + (point.y() - frame.y()) * displayed.height / frame.span();
            float opacity=(float)(1-.16*rank);
            if(previous!=null && insideMap(x,y)) {
                double px=padding()+(previous.x()-frame.x())*displayed.width/frame.span();
                double py=mapTop()+(previous.y()-frame.y())*displayed.height/frame.span();
                if(insideMap(px,py)) {
                    graphics.ZRB();
                    try {
                        graphics.sCA(INDEXED.beI(.34f*opacity)); graphics.BBg(Math.max(1,wGt(1L)));
                        graphics.gNZ(); graphics.Gef(px,py); graphics.beI(x,y); graphics.wLf();
                    } finally {graphics.jTs();}
                }
            }
            previous=point;
            if (!insideMap(x, y)) continue;
            var color = color(point.kind());
            if (selected != null && point.file().equals(selected.file())) {
                circle(graphics, TEXT, x, y, wGt(7L));
                circle(graphics, color, x, y, wGt(5L));
            } else {
                float fade = Math.max(0,1 - (float) (now - visit.playedAt) / TRAIL_NANOS);
                circle(graphics,color.beI(opacity*(.4f+.36f*fade)),x,y,wGt(6L));
                circle(graphics,MAP,x,y,wGt(4L));
                circle(graphics,color,x,y,wGt(2L));
            }
        }
    }

    private boolean insideMap(double x, double y) {
        return mapWidth() > 0 && mapHeight() > 0 && x >= padding() && x <= padding() + mapWidth()
                && y >= mapTop() && y <= mapTop() + mapHeight();
    }

    @Override
    public void beI(ijY graphics) {
        if (ui != null) { ui.paint(graphics); return; }
        fill(graphics, BACKGROUND, 0, 0, rtK(), cBV());
        fill(graphics, MAP, padding(), mapTop(), mapWidth(), mapHeight());
        paintAxes(graphics);
        double radius = wGt(view.span() == 1 ? 2L : 3L);
        for (Marker dot : dots) {
            circle(graphics, color(dot.point.kind()), dot.x, dot.y, radius);
        }
        paintHistory(graphics);
        if (reference != null && displayed != null && displayed.view.equals(view)) {
            double x = padding() + (reference.x() - view.x()) * displayed.width / view.span();
            double y = mapTop() + (reference.y() - view.y()) * displayed.height / view.span();
            if (insideMap(x, y)) {
                circle(graphics, WARNING, x, y, wGt(8L));
                circle(graphics, MAP, x, y, wGt(6L));
                circle(graphics, color(reference.kind()), x, y, wGt(4L));
            }
        }
        var font = kJ_().beI(fxI(), this);
        graphics.beI(font);
        text(graphics, font, wGt(21L), "Sample Clusters", TEXT);
        if (index == null) return;
        paintSearchField(graphics, font);
        var snapshot = index.snapshot();
        String summary = snapshot.folders().isEmpty() ? "Demo sounds" : snapshot.count() + " samples";
        if (snapshot.invalid() > 0) summary += " · " + snapshot.invalid() + " unreadable";
        text(graphics, font, wGt(95L), summary, MUTED);
        var progress = index.progress();
        String status = progress == null ? index.status() : progress.label();
        if (status.isEmpty() && snapshot.needsAnalysis()) {
            status = snapshot.galaxy().analyzed() + " / " + snapshot.count() + " audio analyzed";
        }
        text(graphics, font, wGt(112L), status, MUTED);
        if (progress != null && progress.fraction() >= 0) {
            fill(graphics, LINE, padding(), wGt(118L), mapWidth(), wGt(4L));
            fill(graphics, INDEXED, padding(), wGt(118L), mapWidth() * progress.fraction(), wGt(4L));
        }
        if (snapshot.unavailable() > 0) {
            long unavailable = snapshot.unavailable();
            String warning = unavailable == 1 ? "1 folder unavailable" : unavailable + " folders unavailable";
            text(graphics, font, wGt(139L), warning, WARNING);
        } else if (searching) {
            text(graphics, font, wGt(139L), "Searching…", MUTED);
        } else if (reference != null) {
            text(graphics, font, wGt(139L), "Similar to " + reference.name(), MUTED);
        } else if (filterBar.value().count() > 0 || !query.f_().isBlank()) {
            String count = matches + (matches == 1 ? " match" : " matches");
            if (snapshot.needsAnalysis()) count += " · analysis incomplete";
            text(graphics, font, wGt(139L), count, MUTED);
        } else if (snapshot.needsAnalysis()) {
            String pending = snapshot.galaxy().analyzed() < snapshot.count()
                    ? "Provisional map · audio analysis incomplete" : "Some filters are still being analyzed";
            text(graphics, font, wGt(139L), pending, MUTED);
        }
        if (reference != null && matches == 0 && !searching) {
            text(graphics, font, mapTop() + wGt(21L), "No similar samples match the filters", MUTED);
        } else if (galaxy.isEmpty() && !searching) {
            boolean filtered = reference != null || filterBar.value().count() > 0 || !query.f_().isBlank();
            String empty = filtered ? snapshot.needsAnalysis()
                    ? "No matches in the available analysis" : "No matching samples" : "No indexed samples";
            text(graphics, font, mapTop() + wGt(21L), empty, MUTED);
        } else if (!searching && displayed != null && displayed.galaxy == galaxy
                && displayed.view.equals(view) && view.span() < 1 && dots.isEmpty()) {
            text(graphics, font, mapTop() + wGt(21L), "No matches in this view · Fit shows all", MUTED);
        }
        String footer = correctionBar.open && pinned != null ? "Correcting " + pinned.name()
                : selectionText.isEmpty() ? "Scroll to zoom · Right-drag to pan" : selectionText;
        if (cBV() > wGt(180L)) {
            long referenceWidth = Math.max(0, mapWidth()
                    - similarButton.rtK() - stopButton.rtK() - correctButton.rtK() - 3 * wGt(5L));
            String label = pinned == null ? "Ctrl+click" : "Ref: " + pinned.name();
            graphics.beI(padding(), cBV() - wGt(59L), fitText(font, label, referenceWidth), MUTED);
            text(graphics, font, cBV() - wGt(8L), footer, selected == null ? MUTED : TEXT);
        }
    }

    private void paintAxes(ijY graphics) {
        var font = kJ_().beI(fxI(), this);
        graphics.beI(font);
        text(graphics, font, mapTop() - wGt(ui==null?10L:32L),
                reference != null && layout.cloud() ? "Similarity rank · nearest sounds surround the reference"
                : layout.cloud() ? "Acoustic similarity · color = category"
                : "Color = category · ? = unknown · click X / Y to change axes", MUTED);
        if (layout.cloud() || mapHeight() < wGt(100L) || searching) return;
        double width = mapWidth(), height = mapHeight();
        for (int tick = 0; tick <= 4; tick++) {
            double value = tick / 4.;
            double x = padding() + (.06 + .86 * value - view.x()) * width / view.span();
            double y = mapTop() + (.92 - .86 * value - view.y()) * height / view.span();
            if (x >= padding() && x <= padding() + width) {
                fill(graphics, LINE, x, mapTop(), wGt(1L), height);
                String label = layout.x().format(value);
                double labelWidth = font.beI(label).BBg();
                graphics.beI(Math.clamp(x - labelWidth / 2, padding(), Math.max(padding(), padding() + width - labelWidth)),
                        mapTop() + height + wGt(16L), label, MUTED);
            }
            if (y >= mapTop() && y <= mapTop() + height) {
                fill(graphics, LINE, padding(), y, width, wGt(1L));
                graphics.beI(padding() + wGt(3L), y - wGt(3L), layout.y().format(value), MUTED);
            }
        }
        text(graphics, font, mapTop() - wGt(12L), "Y ↑ " + layout.y().describe(), MUTED);
        text(graphics, font, mapTop() + mapHeight() + wGt(28L), "X → " + layout.x().describe(), MUTED);
        double unknownX = padding() + (.98 - view.x()) * width / view.span();
        double unknownY = mapTop() + (.98 - view.y()) * height / view.span();
        if (insideMap(unknownX, unknownY)) graphics.beI(unknownX - wGt(4L), unknownY, "?", MUTED);
    }

    private void paintSearchField(ijY graphics, iiG font) {
        var row = searchRow();
        double border = wGt(1L);
        if (row.width > 2 * border && row.height > 2 * border) {
            fill(graphics, INPUT_BORDER, row.x, row.y, row.width, row.height);
            fill(graphics, MAP, row.x + border, row.y + border, row.width - 2 * border, row.height - 2 * border);
        }
        double baseline = row.y + (row.height + font.beI().beI() - font.beI().Gef()) / 2.0;
        String label = fitText(font, "Search", Math.max(0, row.x - padding() - wGt(4L)));
        graphics.beI(padding(), baseline, label, MUTED);
    }

    private long padding() { return ui == null ? wGt(32L) : ui.left(); }
    private long mapTop() { return wGt(ui==null?256L:288L); }
    private long mapWidth() { return Math.max(0, rtK() - padding() - (ui==null?wGt(32L):ui.margin())); }
    private long mapHeight() {
        if (ui != null) return Math.max(0, ui.playerTop() - mapTop() - wGt(104L));
        return Math.max(0, cBV() - mapTop() - wGt(108L) - filterBar.height() - correctionBar.height());
    }

    private void text(ijY graphics, iiG font, long y, String label, SZB color) {
        if (y <= 0 || y >= cBV() || label.isEmpty()) return;
        graphics.beI(padding(), y, fitText(font, label, mapWidth()), color);
    }

    private static String fitText(iiG font, String label, long width) {
        if (font.beI(label).BBg() > width) {
            int low = 0, high = label.codePointCount(0, label.length());
            while (low < high) {
                int mid = (low + high + 1) / 2;
                String prefix = label.substring(0, label.offsetByCodePoints(0, mid)) + "…";
                if (font.beI(prefix).BBg() <= width) low = mid;
                else high = mid - 1;
            }
            if (low == 0) return "";
            label = label.substring(0, label.offsetByCodePoints(0, low)) + "…";
        }
        return label;
    }

    private static void circle(ijY graphics, SZB color, double x, double y, double radius) {
        graphics.sCA(color);
        graphics.Gef(x, y, radius);
        graphics.scr();
    }

    private static void fill(ijY graphics, SZB color, double x, double y, double width, double height) {
        if (width <= 0 || height <= 0) return;
        graphics.sCA(color);
        graphics.Gef(x, y, width, height);
        graphics.scr();
    }

    /** Layout and interaction state shared by the docked and expanded representations. */
    private final class SampleUi {
        private final SampleColumns columns = new SampleColumns(tableState());
        private final SamplePack pack = new SamplePack();
        private final java.util.Random random = new java.util.Random();
        private final List<Hit> hits = new ArrayList<>();
        private final java.util.concurrent.ExecutorService audioWorker = java.util.concurrent.Executors.newSingleThreadExecutor(
                Thread.ofPlatform().daemon(true).name("sample-clusters-waveform").factory());
        private String page = "Map", overlay;
        private List<Galaxy.Point> rows = List.of();
        private int scroll, horizontal, overlayScroll, packScroll;
        private final Filters.Category[] categoryGroups={Filters.Category.DRUMS,Filters.Category.BASS,Filters.Category.TONAL,Filters.Category.TEXTURES};
        private final long[] categoryCounts=new long[4];
        private int rowsRevision;
        private boolean rowsStale = true;
        private List<SampleColumns.Column> draftColumns;
        private SamplePack.Recipe draftRecipe;
        private SampleAudio audio;
        private java.util.concurrent.Future<?> audioTask;
        private int audioRevision;
        private boolean loop, paused, wasPlaying, inserting;
        private boolean restoreColumnWidths;
        private final List<Hit> lengthTracks = new ArrayList<>();
        private com.bitwig.flt.control_surface.values.RangedValueTarget cueGain;
        private com.bitwig.flt.control_surface.values.ValueAtomParameterTarget cueParameter;
        private final xEo columnQuery = new xEo("");
        private final edN columnSearch;
        private final edN columnEditor;
        private double resumeBeat;
        private String message = "";
        private long modalX, modalY, modalW, modalH;
        private record Hit(long x, long y, long w, long h, String tip, Runnable action, Galaxy.Point point,
                           SampleColumns.Column column, boolean edge) {
            boolean contains(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
        }
        private java.util.Map<String,Object> tableState() {
            var state=panel.state();var settings=bml.api.Bml.mod("sample-clusters").settings();
            if(!state.containsKey("columns")) {
                state.put("columns",settings.get("table.columns",""));
                state.put("sort",settings.get("table.sort","NAME"));
                state.put("descending",Boolean.parseBoolean(settings.get("table.descending","false")));
                var favorites=new ArrayList<String>();
                for(String path:settings.get("table.favorites","").split(","))try {
                    if(!path.isEmpty())favorites.add(new String(java.util.HexFormat.of().parseHex(path),java.nio.charset.StandardCharsets.UTF_8));
                }catch(IllegalArgumentException ignored){}
                state.put("favorites",favorites);
            }
            return state;
        }
        SampleUi() {
            columnEditor=edN.beI(new eem(columnQuery));columnEditor.a_(zfc.beI());columnEditor.Gef(zfc.beI());
            columnSearch=columnEditor;IvP(columnSearch);
            columnQuery.addListener(event->{overlayScroll=0;OCx();});
            columns.onSave(() -> {
                var settings=bml.api.Bml.mod("sample-clusters").settings();
                settings.put("table.columns",String.valueOf(panel.state().get("columns")));
                settings.put("table.sort",String.valueOf(panel.state().get("sort")));
                settings.put("table.descending",String.valueOf(panel.state().get("descending")));
                settings.put("table.favorites",String.join(",",columns.favorites.stream().map(p->java.util.HexFormat.of().formatHex(p.getBytes(java.nio.charset.StandardCharsets.UTF_8))).toList()));
            });
            if (panel.state().get("browser-page") instanceof String stored && List.of("Map", "List", "Pack").contains(stored)) page = stored;
            panel.onDispose(() -> { audioWorker.shutdownNow(); });
            searchWorker.scheduleWithFixedDelay(() -> drf.EO().asyncExec(() -> {
                if (disposed) return;
                boolean playing = panel.previewPlaying();
                if (wasPlaying && !playing && !paused && previewRequested) {
                    // A preview that ended by itself is no longer requested; idle panels stop repainting.
                    if (!loop || !panel.playFrom(0)) {
                        previewRequested = false;
                        updateSearchControls();
                    }
                    OCx();
                }
                wasPlaying = playing;
                if (playing) OCx();
            }), 100, 50, TimeUnit.MILLISECONDS);
        }
        void gain(double normalized) {
            try {
                var app=com.bitwig.flt.app.Hvv.mEL();var window=app==null?null:app.LRq();var tab=window==null?null:window.DYQ();
                if(tab==null || !(tab.Anf() instanceof com.bitwig.flt.document.core.master.CmH document))return;
                var atom=document.eNb();
                cueParameter=com.bitwig.flt.control_surface.values.ValueAtomParameterTarget.createForAtom((bitwig.obf.Wrh)atom);
                cueGain=cueParameter.getValueTarget();
                document.waj().asyncExec(()->{cueParameter.startedAdjusting(false,true);
                    try{cueGain.setCurrentValue(cueGain.normalizedValueToValue(Math.clamp(normalized,0,1)));}
                    finally{cueParameter.finishedAdjusting(false,true);}drf.EO().asyncExec(SampleMap.this::OCx);});
            } catch(RuntimeException|LinkageError failure){message="Cue gain unavailable: "+failure.getMessage();OCx();}
        }
        boolean wide() { return rtK() >= wGt(1100L); }
        boolean tiny() { return rtK() < wGt(560L); }
        long margin() { return wGt(tiny()?16L:32L); }
        long left() { return wide()?wGt(288L):margin(); }
        long playerTop() { return Math.max(wGt(320L), cBV() - wGt(wide() ? 184L : tiny()?328L:304L)); }
        WaveBounds waveBounds() {
            long x=wide()?wGt(416L):margin();
            return new WaveBounds(x,playerTop()+wGt(80L),Math.max(0,rtK()-x-margin()),wGt(48L));
        }
        SearchRow searchRow() {
            return new SearchRow(margin(), wGt(wide() ? 80L : 128L),
                    Math.max(0, wide() ? wGt(440L) : rtK() - 2*margin()), wGt(32L), 0, 0);
        }
        void layout() {
            clearTooltip();
            // These controls remain the existing native actions; the shell draws their replacements.
            for (var widget : List.of(foldersButton, rescanButton, pauseScanButton, resumeScanButton, zoomOutButton, zoomInButton, fitButton,
                    similarButton, stopButton, correctButton, clearButton, cloudButton, characterButton,
                    lengthButton, xAxisButton, yAxisButton, scrubbingCheckbox, filterBar.toggle, filterBar.reset)) widget.beI(0, 0, 0, 0);
            for (var widget : historyButtons) widget.beI(0, 0, 0, 0);
            for (var widget : filterBar.typeButtons) widget.beI(0, 0, 0, 0);
            for (var widget : filterBar.pickers) widget.beI(0, 0, 0, 0);
            for (var picker : Picker.values()) for (var widget : filterBar.options(picker)) widget.beI(0, 0, 0, 0);
            var search = searchRow();
            boolean showSearch = !page.equals("Pack") && overlay == null;
            boolean showColumns="Columns".equals(overlay);
            // End native caret updates before hiding an editor or switching to a modal.
            if((!showSearch&&searchField.rtK()>0)||(!showColumns&&columnSearch.rtK()>0))SampleMap.this.ju_();
            // The native editor paints text at its top, rather than centering it in its bounds.
            searchField.beI(search.x + wGt(8L), search.y + wGt(10L), showSearch ? Math.max(0, search.width - wGt(16L)) : 0,
                    showSearch ? wGt(16L) : 0);
            long dialogWidth=Math.min(wGt(608L),rtK()-wGt(32L));
            columnSearch.beI((rtK()-dialogWidth)/2+wGt(32L),wGt(160L),showColumns?dialogWidth-wGt(64L):0,showColumns?wGt(28L):0);
            panel.searchField(showColumns?columnEditor:showSearch?searchEditor:null);
            correctionBar.layout(playerTop(), wGt(24L), wGt(8L));
            hits.clear(); displayed = null;
        }
        void changed() { iL_(); OCx(); }
        void runAction(Runnable action){try{action.run();}catch(RuntimeException|LinkageError failure){message="Action failed: "+failure.getMessage();bml.api.Bml.mod("sample-clusters").log(message,failure);OCx();}}
        /** Counts and (for a visible list) sorted rows are computed on the worker, then applied on the UI thread. */
        void refreshRows() {
            if (disposed) return;
            if(index!=null)columns.roots=index.snapshot().folders();
            boolean sortRows = page.equals("List");
            rowsStale = !sortRows;
            int revision = ++rowsRevision;
            var source = galaxy; var anchor = reference; var sorter = columns.sorter();
            searchWorker.execute(() -> {
                var counts = new long[categoryGroups.length];
                for(var point:source.allPoints())for(int i=0;i<categoryGroups.length;i++)if(categoryGroups[i].matches(point.kind()))counts[i]++;
                var sorted = sortRows ? sorter.sort(source.allPoints(), anchor) : null;
                drf.EO().asyncExec(() -> {
                    if (disposed || revision != rowsRevision) return;
                    System.arraycopy(counts, 0, categoryCounts, 0, counts.length);
                    if (sorted != null) { rows = sorted; scroll = Math.min(scroll, Math.max(0, rows.size() - 1)); }
                    OCx();
                });
            });
        }
        void switchPage(String next) {
            page = next; panel.state().put("browser-page", next); overlay = null;
            if (next.equals("List") && rowsStale) refreshRows();
            changed();
        }
        void show(String name) {
            overlay = name; overlayScroll = 0; correctionBar.open=false; changed();
            if(name.equals("Columns"))drf.EO().asyncExec(()->{if("Columns".equals(overlay))focusColumns();});
        }
        void focusColumns() {
            panel.searchField(columnEditor);
            panel.focusSearch();
        }
        void loadAudio(Galaxy.Point point) {
            // A new preview may not report playback yet; end detection waits until it does.
            paused = false; resumeBeat = 0; wasPlaying = false;
            if (audio != null && audio.file().equals(point.file())) return;
            audio = null; int revision = ++audioRevision;
            if (audioTask != null) audioTask.cancel(true);
            audioTask = audioWorker.submit(() -> {
                var measured = SampleAudio.read(point.file());
                drf.EO().asyncExec(() -> { if (!disposed && audioRevision == revision) { audio = measured; OCx(); } });
            });
        }
        void generate(SamplePack.Mode mode) {
            if (sourceGalaxy == null) return;
            pack.generate(sourceGalaxy.allPoints(), mode, random);
            message = "Pack #" + pack.revision + " · " + pack.slots.stream().filter(s -> s.point != null).count() + " / " + pack.slots.size() + " slots filled";
            changed();
        }
        void create(SamplePack.Slot slot) {
            if (inserting) return;
            var chosen = slot == null ? pack.slots.stream().filter(s -> s.note >= 0).toList() : List.of(slot);
            if (chosen.isEmpty() || chosen.stream().anyMatch(s -> s.point == null)) {
                message = "Fill all requested slots before creating the " + (slot == null ? "kit" : "Sampler"); OCx(); return;
            }
            inserting = true; message = "Creating " + (slot == null ? "Drum Machine…" : "Sampler…"); OCx();
            PackInsertion.create(chosen.stream().map(s -> new PackInsertion.Sample(s.label(), s.note, s.point.file())).toList(),
                    slot == null, result -> { inserting = false; message = result; OCx(); });
        }
        void playPause() {
            if (selected == null) return;
            if (panel.previewPlaying()) { resumeBeat = Math.max(0, panel.playheadBeats()); panel.stopPreview(); paused = true; }
            else { paused = false; wasPlaying = false; if (panel.playFrom(resumeBeat)) previewRequested = true; else audition(selected); }
            OCx();
        }
        void stop() { paused = false; resumeBeat = 0; wasPlaying = false; stopPreview(); }
        void seek(double fraction) {
            double duration = panel.previewDurationBeats();
            if (selected == null || !Double.isFinite(duration) || duration <= 0) return;
            resumeBeat = Math.clamp(fraction, 0, 1) * duration;
            paused = false; wasPlaying = false; previewRequested |= panel.playFrom(resumeBeat); OCx();
        }
        void label(ijY g, iiG font, long x, long y, long width, String value, SZB tint) {
            if (y < 0 || y > cBV()) return;
            g.beI(x, y, fitText(font, value, Math.max(0, width)), tint);
        }
        void hit(long x, long y, long w, long h, String tip, Runnable action, Galaxy.Point point) {
            if (w > 0 && h > 0) hits.add(new Hit(x,y,w,h,tip,action,point,null,false));
        }
        void control(ijY g, iiG f, long x, long y, long w, String title, boolean active, Runnable action) {
            control(g,f,x,y,w,title,active,action,true);
        }
        void control(ijY g, iiG f, long x, long y, long w, String title, boolean active, Runnable action, boolean enabled) {
            long h = wGt(32L);
            fill(g, active ? SZB.beI(49, 73, 65) : SZB.beI(35, 43, 50), x, y, w, h);
            if (active) { fill(g, SZB.beI(168, 201, 188), x, y, w, wGt(1L)); }
            buttonCaption(g,f,x,y,w,h,title,!enabled ? MUTED : active ? SZB.beI(168, 201, 188) : TEXT);
            if (enabled) hit(x,y,w,h,title,action,null);
        }
        void buttonCaption(ijY g,iiG f,long x,long y,long w,long h,String title,SZB tint) {
            String text=fitText(f,title,Math.max(0,w-wGt(12L)));
            double baseline=y+(h+f.beI().beI()-f.beI().Gef())/2.0;
            g.beI(x+(w-f.beI(text).BBg())/2.0,baseline,text,tint);
        }
        void paint(ijY g) {
            hits.clear();
            lengthTracks.clear();
            fill(g, SZB.beI(20,25,29), 0,0,rtK(),cBV());
            var f = kJ_().beI(fxI(), SampleMap.this); g.beI(f);
            fill(g, SZB.beI(29,36,42),0,0,rtK(),wGt(64L));
            label(g,f,margin(),wGt(36L),rtK()-wGt(tiny()?192L:288L),rtK()<wGt(400L)?"SC":"Sample Clusters",TEXT);
            control(g,f,rtK()-wGt(tiny()?168L:224L),wGt(16L),wGt(tiny()?80L:112L),"Folders…",false,library::editFolders,
                    index == null || !index.busy());
            control(g,f,rtK()-wGt(tiny()?80L:104L),wGt(16L),wGt(tiny()?64L:88L),library.scanActionCaption(),false,
                    library::scanAction,library.scanActionEnabled());
            if (wide() && index != null) label(g,f,wGt(720L),wGt(36L),rtK()-wGt(960L),
                    index.snapshot().count()+" samples · "+index.snapshot().folders().size()+" folders",MUTED);
            long navX = wide() && !page.equals("Pack") ? wGt(496L) : margin();
            for (String name : List.of("Map","List","Pack")) {
                long width = tiny()?Math.max(wGt(32L),(rtK()-2*margin()-wGt(56L))/3):wGt(name.equals("Pack") ? 160L : 88L);
                control(g,f,navX,wGt(80L),width,name.equals("Pack")&&!tiny()?"Pack Generator":name,page.equals(name),() -> switchPage(name)); navX += width+wGt(8L);
            }
            if (!page.equals("Pack")) {
                var s = searchRow(); fill(g,LINE,s.x,s.y,s.width,s.height); fill(g,BACKGROUND,s.x+wGt(1L),s.y+wGt(1L),s.width-wGt(2L),s.height-wGt(2L));
                if (query.f_().isEmpty()) label(g,f,s.x+wGt(12L),s.y+wGt(21L),s.width-wGt(24L),"Search samples, categories, or name:…",MUTED);
                hit(s.x,s.y,s.width,s.height,"Search samples",()->panel.focusSearch(),null);
                long extraY = wGt(wide()?80L:176L);
                long quarter=(mapWidth()-wGt(24L))/4;
                control(g,f,wide()?rtK()-wGt(240L):margin(),extraY,tiny()?quarter:wGt(112L),"Filters "+filterBar.value.count(),filterBar.value.count()>0,() -> show("Filters"));
                control(g,f,wide()?rtK()-wGt(120L):tiny()?margin()+quarter+wGt(8L):wGt(152L),extraY,tiny()?quarter:wGt(88L),"Clear all",false,SampleMap.this::clearSearch);
                if(wide())control(g,f,rtK()-wGt(472L),wGt(80L),wGt(224L),layout.caption(),false,()->show("Projection"));
            } else {
                if(wide()) {
                    control(g,f,rtK()-wGt(512L),wGt(80L),wGt(256L),"Source: "+(pack.recipe.source==null?"All indexed folders":pack.recipe.source.getFileName()),false,()->{draftRecipe=pack.recipe.copy();show("Recipe");});
                    control(g,f,rtK()-wGt(240L),wGt(80L),wGt(208L),"Library filters…",false,()->{draftRecipe=pack.recipe.copy();show("Recipe");});
                } else control(g,f,tiny()?margin():rtK()-wGt(176L),wGt(tiny()?128L:80L),tiny()?rtK()-2*margin():wGt(144L),"Recipe…",false,() -> { draftRecipe=pack.recipe.copy(); show("Recipe"); });
            }
            control(g,f,navX,wGt(80L),wGt(32L),expanded?"↙":"↗",false,()->expandAction.run());
            if (wide()) {
                fill(g,SZB.beI(29,36,42),0,wGt(128L),wGt(256L),Math.max(0,playerTop()-wGt(128L)));
                if (page.equals("Pack")) paintRecipeSummary(g,f); else paintFilters(g,f,wGt(32L),wGt(144L),wGt(192L),false);
            }
            if (page.equals("Map")) paintMap(g,f);
            else if (page.equals("List")) paintList(g,f);
            else paintPack(g,f);
            if(wide()&&!page.equals("Pack")&&reference==null)paintFilterChips(g,f);
            if(correctionBar.open)fill(g,MAP,left(),playerTop()-correctionBar.height(),mapWidth(),correctionBar.height());
            paintPlayer(g,f);
            fill(g,SZB.beI(20,25,29),0,cBV()-wGt(32L),rtK(),wGt(32L));
            String status = message;
            if (index != null && (status.isEmpty() || index.busy())) status = index.progress()!=null?index.progress().label():index.status();
            if (status.isBlank()) status=searching?"Searching…":matches+" matches · Click to preview · Drag original files · Shift to scrub";
            label(g,f,wGt(32L),cBV()-wGt(12L),rtK()-wGt(64L),status,MUTED);
            if (index != null && index.progress()!=null && index.progress().fraction()>=0)
                fill(g,INDEXED,0,cBV()-wGt(32L),rtK()*index.progress().fraction(),wGt(2L));
            if (overlay != null) paintOverlay(g,f);
        }
        void paintFilterChips(ijY g,iiG f) {
            var value=filterBar.value;var names=new ArrayList<String>();var actions=new ArrayList<Runnable>();
            if(value.form()!=null){names.add(value.form().label);actions.add(()->filterBar.chooseForm(value.form()));}
            if(value.category()!=null){names.add(value.category().label);actions.add(()->filterBar.chooseCategory(null));}
            if(value.root()!=null){names.add("Note "+Pitch.ROOTS.get(value.root()));actions.add(()->filterBar.chooseRoot(null));}
            if(value.mode()!=null){names.add(value.mode().label);actions.add(()->filterBar.chooseMode(null));}
            if(value.minLength()>0||Double.isFinite(value.maxLength())) {
                names.add(value.minLength()==0?String.format(java.util.Locale.ROOT,"≤ %.2f s",value.maxLength()):!Double.isFinite(value.maxLength())?String.format(java.util.Locale.ROOT,"≥ %.2f s",value.minLength()):String.format(java.util.Locale.ROOT,"%.2f–%.2f s",value.minLength(),value.maxLength()));
                actions.add(()->filterBar.change(new Filters(value.form(),value.category(),value.root(),value.mode())));
            }
            long x=left()+wGt(336L),end=rtK()-wGt(page.equals("List")?176L:32L);
            for(int i=0;i<names.size();i++) {
                if(x+wGt(128L)>end)break;
                control(g,f,x,wGt(144L),wGt(128L),names.get(i)+"  ×",true,actions.get(i));x+=wGt(136L);
            }
        }
        void paintMap(ijY g, iiG f) {
            long titleY = wGt(wide()?164L:236L);
            label(g,f,left(),titleY,mapWidth()/2,"Sample map · "+matches+" matches",TEXT);
            if(reference!=null) {
                referenceLabel(g,f,rtK()-margin()-wGt(144L),titleY,Math.max(0,mapWidth()*2/3-wGt(144L)));
                control(g,f,rtK()-margin()-wGt(128L),titleY-wGt(21L),wGt(128L),"Exit similar",true,()->{leaveSimilar();requestSearch();});
            }
            if (wide()) {
                control(g,f,left(),wGt(192L),wGt(192L),"X  "+layout.x().label,false,() -> changeLayout(new MapLayout(false,layout.x().next(),layout.y())));
                control(g,f,left()+wGt(200L),wGt(192L),wGt(192L),"Y  "+layout.y().label,false,() -> changeLayout(new MapLayout(false,layout.x(),layout.y().next())));
                control(g,f,left()+wGt(512L),wGt(192L),wGt(152L),"Scrubbing: "+(scrubbing.getBoolValue()?"On":"Off"),scrubbing.getBoolValue(),()->{scrubbing.setBoolValue(!scrubbing.getBoolValue());OCx();});
                control(g,f,rtK()-wGt(136L),wGt(192L),wGt(104L),"Fit map",false,() -> changeView(Galaxy.View.FIT));
            } else {
                long quarter=(mapWidth()-wGt(24L))/4;
                control(g,f,tiny()?left()+2*(quarter+wGt(8L)):rtK()-wGt(240L),wGt(176L),tiny()?quarter:wGt(120L),layout.caption(),false,() -> show("Projection"));
                control(g,f,tiny()?left()+3*(quarter+wGt(8L)):rtK()-wGt(112L),wGt(176L),tiny()?quarter:wGt(80L),"Fit",false,() -> changeView(Galaxy.View.FIT));
            }
            fill(g,SZB.beI(16,21,25),left(),mapTop(),mapWidth(),mapHeight());
            paintAxes(g);
            for (var dot:dots) circle(g,color(dot.point.kind()),dot.x,dot.y,wGt(view.span()==1?2L:3L));
            paintHistory(g);
            for (var point : new Galaxy.Point[]{reference,pinned}) if (point!=null) {
                double x=left()+(point.x()-view.x())*mapWidth()/view.span(), y=mapTop()+(point.y()-view.y())*mapHeight()/view.span();
                if (insideMap(x,y)) { circle(g,WARNING,x,y,wGt(9L)); circle(g,MAP,x,y,wGt(7L)); circle(g,color(point.kind()),x,y,wGt(4L)); }
            }
            var detail=tooltipPoint;
            if(detail!=null) {
                var placed=galaxy.find(detail.file());
                if(placed!=null) {
                    double px=left()+(placed.x()-view.x())*mapWidth()/view.span(),py=mapTop()+(placed.y()-view.y())*mapHeight()/view.span();
                    long width=Math.min(wGt(256L),mapWidth()-wGt(16L));
                    if(width>0&&insideMap(px,py)&&mapHeight()>=wGt(80L)) {
                        long x=(long)Math.clamp(px+wGt(16L),left()+wGt(8L),left()+mapWidth()-width-wGt(8L));
                        long y=(long)Math.clamp(py-wGt(40L),mapTop()+wGt(8L),mapTop()+mapHeight()-wGt(72L));
                        fill(g,LINE,x,y,width,wGt(64L));fill(g,MAP,x+wGt(1L),y+wGt(1L),width-wGt(2L),wGt(62L));
                        label(g,f,x+wGt(12L),y+wGt(24L),width-wGt(24L),detail.name(),TEXT);
                        var facts=new ArrayList<String>();
                        facts.add(detail.kind().label); facts.add(detail.formLabel());
                        for(var column:List.of(SampleColumns.Column.NOTE,SampleColumns.Column.LENGTH)) {
                            var value=columns.display(column,detail,null);
                            if(!value.isBlank()&&!value.equals("—"))facts.add(value);
                        }
                        label(g,f,x+wGt(12L),y+wGt(48L),width-wGt(24L),String.join(" · ",facts),MUTED);
                    }
                }
            }
            if (galaxy.isEmpty()) label(g,f,left()+wGt(16L),mapTop()+wGt(32L),mapWidth()-wGt(32L),searching?"Searching…":"No matching samples · loosen the filters",MUTED);
            long y=playerTop()-wGt(48L); long x=left();
            if(!history.isEmpty())label(g,f,x,y-wGt(8L),mapWidth(),"History · newest → older",MUTED);
            boolean compact=mapWidth()<wGt(480L);
            long arrowGap=wGt(compact?16L:24L);
            long width=Math.max(0,(mapWidth()-4*arrowGap)/HISTORY_SIZE);
            for(int i=0;i<history.size();i++) {
                int position=i; float opacity=(float)(1-.16*i);
                fill(g,SZB.beI(35,43,50).beI(opacity),x,y,width,wGt(32L));
                buttonCaption(g,f,x,y,width,wGt(32L),compact?Integer.toString(i+1):history.get(i).point.name(),TEXT.beI(opacity));
                hit(x,y,width,wGt(32L),"History "+(i+1)+": "+history.get(i).point.name(),()->revisit(position),null);
                if(i+1<history.size())g.beI(x+width+(arrowGap-f.beI("→").BBg())/2.0,
                        y+(wGt(32L)+f.beI().beI()-f.beI().Gef())/2.0,"→",MUTED.beI(opacity));
                x+=width+arrowGap;
            }
        }
        long listTop() { return wGt(wide()?192L:256L)+(reference==null?0:wGt(64L)); }
        void referenceLabel(ijY g,iiG f,long right,long baseline,long width) {
            String text=fitText(f,"REFERENCE  "+reference.name(),Math.max(0,width));
            g.beI(right-f.beI(text).BBg(),baseline,text,INDEXED);
        }
        long columnWidth(SampleColumns.Column column){return column==SampleColumns.Column.NAME&&!wide()?Math.min(wGt(columns.width(column)),Math.max(wGt(96L),mapWidth()-wGt(40L))):wGt(columns.width(column));}
        void paintList(ijY g,iiG f) {
            label(g,f,left(),wGt(wide()?164L:236L),mapWidth()-wGt(160L),"Sample list · "+(reference==null?matches+" matches":rows.size()+" similar results"),TEXT);
            control(g,f,rtK()-wGt(160L),wGt(wide()?144L:216L),wGt(128L),"Columns…",false,()-> {draftColumns=new ArrayList<>(columns.visible);restoreColumnWidths=false;columnQuery.setValue("");show("Columns");});
            long top=listTop();
            if(reference!=null) {
                fill(g,MAP,left(),top-wGt(56L),mapWidth(),wGt(48L));
                referenceLabel(g,f,rtK()-margin()-wGt(144L),top-wGt(27L),mapWidth()-wGt(160L));
                control(g,f,rtK()-margin()-wGt(128L),top-wGt(48L),wGt(128L),"Exit similar",true,()->{leaveSimilar();requestSearch();});
            }
            long x=left()-wGt(horizontal);
            fill(g,MAP,left(),top,mapWidth(),wGt(32L));
            var visible=new ArrayList<>(columns.visible);
            if(reference!=null) {
                visible.remove(SampleColumns.Column.SIMILARITY);
                visible.add(visible.indexOf(SampleColumns.Column.NAME)+1,SampleColumns.Column.SIMILARITY);
            }
            for(var column:visible) {
                long w=columnWidth(column);
                long visibleLeft=Math.max(left(),x),visibleRight=Math.min(rtK()-margin(),x+w);
                if(visibleRight>visibleLeft) {
                    String title=column.label+(columns.sort==column?(columns.descending?" ↓":" ↑"):"");
                    label(g,f,visibleLeft+wGt(8L),top+wGt(21L),Math.max(0,visibleRight-visibleLeft-wGt(16L)),title,MUTED);
                    hits.add(new Hit(visibleLeft,top,visibleRight-visibleLeft,wGt(32L),title,()->{columns.sortBy(column);refreshRows();OCx();},null,column,false));
                    if(x+w<=rtK()-margin()&&x+w-wGt(6L)>=left())hits.add(new Hit(x+w-wGt(6L),top,wGt(6L),wGt(32L),"Resize "+column.label,()->{},null,column,true));
                }
                x+=w;
            }
            int capacity=(int)Math.max(0,(playerTop()-top-wGt(80L))/wGt(32L));
            scroll=Math.clamp(scroll,0,Math.max(0,rows.size()-capacity));
            for(int r=0;r<capacity && scroll+r<rows.size();r++) {
                var point=rows.get(scroll+r); long y=top+wGt(32L)*(r+1);
                fill(g,pinned!=null && pinned.file().equals(point.file())?SZB.beI(42,57,65):(r%2==0?SZB.beI(23,29,34):MAP),left(),y,mapWidth(),wGt(32L));
                hit(left(),y,mapWidth(),wGt(32L),point.file().toString(),()->choose(point),point);
                x=left()-wGt(horizontal);
                for(var column:visible) {
                    long w=columnWidth(column);
                    long visibleLeft=Math.max(left(),x),visibleRight=Math.min(rtK()-margin(),x+w);
                    if(visibleRight>visibleLeft) {
                        label(g,f,visibleLeft+wGt(8L),y+wGt(21L),Math.max(0,visibleRight-visibleLeft-wGt(16L)),columns.display(column,point,reference),column==SampleColumns.Column.NAME?TEXT:MUTED);
                        if(column==SampleColumns.Column.FAVORITE) hit(visibleLeft,y,visibleRight-visibleLeft,wGt(32L),"Toggle favorite",()->{columns.favorite(point);refreshRows();OCx();},null);
                    }
                    x+=w;
                }
            }
            long y=playerTop()-wGt(48L);
            control(g,f,left(),y,wGt(40L),"‹",false,()->{horizontal=Math.max(0,horizontal-120);OCx();});
            control(g,f,left()+wGt(48L),y,wGt(40L),"›",false,()->{horizontal=Math.min(Math.max(0,(int)((visible.stream().mapToLong(this::columnWidth).sum()-mapWidth())/wGt(1L))),horizontal+120);OCx();});
            label(g,f,left()+wGt(104L),y+wGt(21L),mapWidth()-wGt(120L),(rows.isEmpty()?0:scroll+1)+"–"+Math.min(rows.size(),scroll+capacity)+" of "+rows.size()+" · Drag headers to reorder / resize",MUTED);
        }
        void choose(Galaxy.Point point) { pin(point); audition(point); }
        void paintPack(ijY g,iiG f) {
            long title=wGt(tiny()?180L:wide()?160L:152L);
            label(g,f,left(),title,mapWidth(),"Starter #"+String.format(java.util.Locale.ROOT,"%04d",pack.revision),TEXT);
            if(wide()) {
                label(g,f,left(),wGt(192L),mapWidth(),pack.slots.size()+" samples · "+pack.slots.stream().filter(s->s.note>=0).count()+" drum pads · "+pack.slots.stream().filter(s->s.note<0).count()+" instrument slots",MUTED);
                control(g,f,rtK()-wGt(384L),wGt(144L),wGt(160L),"Similar pack",false,()->generate(SamplePack.Mode.SIMILAR));
                control(g,f,rtK()-wGt(216L),wGt(144L),wGt(184L),"Randomize",true,()->generate(SamplePack.Mode.RANDOM));
            } else {
                long y=wGt(184L),third=(mapWidth()-wGt(16L))/3;
                control(g,f,left(),y,third,"Generate pack",false,()->generate(SamplePack.Mode.GENERATE));
                control(g,f,left()+third+wGt(8L),y,third,"Similar pack",false,()->generate(SamplePack.Mode.SIMILAR));
                control(g,f,left()+2*(third+wGt(8L)),y,third,"Randomize",true,()->generate(SamplePack.Mode.RANDOM));
            }
            long top=wGt(224L), bottom=playerTop();
            fill(g,SZB.beI(29,36,42),left(),top,mapWidth(),Math.max(0,bottom-top));
            var drums=pack.slots.stream().filter(s->s.note>=0).toList();
            var instruments=pack.slots.stream().filter(s->s.note<0).toList();
            int cols=(int)Math.clamp((mapWidth()-wGt(16L))/wGt(136L),1,4);
            long contentHeight=wGt(wide()?192L:128L)+Math.ceilDiv(drums.size(),cols)*wGt(80L)+instruments.size()*wGt(32L);
            packScroll=(int)Math.min(packScroll,Math.max(0,(contentHeight-(bottom-top))/wGt(1L)));
            long gap=wGt(wide()?32L:8L),inset=wGt(wide()?16L:8L);
            long cardsTop=top+wGt(wide()?80L:64L)-wGt(packScroll),cardW=(mapWidth()-2*inset-gap*(cols-1))/cols;
            if(top-wGt(packScroll)>=top) {
                label(g,f,left()+wGt(16L),top+wGt(28L)-wGt(packScroll),mapWidth()/2,"Drum kit · "+drums.size()+" pads",TEXT);
                control(g,f,tiny()?left()+mapWidth()/2:rtK()-wGt(272L),top+wGt(16L),tiny()?mapWidth()/2-wGt(8L):wGt(224L),inserting?"Creating…":tiny()?"+ Drum Machine":"+ Create Drum Machine",true,()->create(null));
            }
            for(int i=0;i<drums.size();i++) {
                var slot=drums.get(i);long x=left()+inset+(i%cols)*(cardW+gap), cy=cardsTop+(i/cols)*wGt(80L);
                if(cy<top || cy+wGt(72L)>bottom) continue;
                fill(g,slot.keep?INDEXED:LINE,x,cy,cardW,wGt(72L));
                fill(g,slot.keep?SZB.beI(33,47,45):SZB.beI(20,25,29),x+wGt(1L),cy+wGt(1L),cardW-wGt(2L),wGt(70L));
                if(cardW>=wGt(200L)) {
                    label(g,f,x+wGt(8L),cy+wGt(22L),wGt(32L),Pitch.ROOTS.get(slot.note%12)+(slot.note/12-2),WARNING);
                    label(g,f,x+wGt(40L),cy+wGt(22L),Math.max(0,cardW-wGt(120L)),slot.label(),TEXT);
                } else {
                    label(g,f,x+wGt(8L),cy+wGt(20L),cardW-wGt(48L),slot.label(),TEXT);
                    label(g,f,x+wGt(8L),cy+wGt(39L),cardW-wGt(48L),Pitch.ROOTS.get(slot.note%12)+(slot.note/12-2),WARNING);
                }
                label(g,f,x+wGt(8L),cy+wGt(60L),cardW-wGt(16L),slot.point==null?"Unfilled":slot.point.name(),MUTED);
                hit(x,cy,cardW,wGt(72L),slot.point==null?slot.reason:slot.point.file().toString(),()->{if(slot.point!=null)choose(slot.point);else {message=slot.reason;OCx();}},slot.point);
                if(cardW>=wGt(200L))control(g,f,x+cardW-wGt(80L),cy+wGt(8L),wGt(32L),"▶",false,()->{if(slot.point!=null)choose(slot.point);});
                keepControl(g,f,x+cardW-wGt(40L),cy+wGt(8L),slot);
            }
            long rowsTop=cardsTop+Math.ceilDiv(drums.size(),cols)*wGt(80L)+wGt(wide()?96L:64L);
            if(rowsTop-wGt(32L)>=top && rowsTop-wGt(32L)<bottom) label(g,f,left()+wGt(16L),rowsTop-wGt(32L),mapWidth(),"Instrument slots",TEXT);
            for(int i=0;i<instruments.size();i++) {
                var slot=instruments.get(i);long ry=rowsTop+i*wGt(32L);
                if(ry<top || ry+wGt(32L)>bottom) continue;
                long x=left()+wGt(8L), createW=wGt(wide()?192L:tiny()?80L:144L), keepX=rtK()-margin()-wGt(16L)-createW-wGt(40L);
                fill(g,SZB.beI(20,25,29),x,ry,mapWidth()-wGt(16L),wGt(32L));
                fill(g,LINE,x,ry+wGt(31L),mapWidth()-wGt(16L),wGt(1L));
                label(g,f,x+wGt(8L),ry+wGt(21L),wGt(wide()?112L:64L),slot.label(),INDEXED);
                label(g,f,x+wGt(wide()?128L:72L),ry+wGt(21L),Math.max(0,keepX-x-wGt(wide()?336L:112L)),slot.point==null?"Unfilled":slot.point.name(),TEXT);
                if(wide()&&slot.point!=null)label(g,f,keepX-wGt(224L),ry+wGt(21L),wGt(168L),columns.display(SampleColumns.Column.NOTE,slot.point,null)+" · "+columns.display(SampleColumns.Column.LENGTH,slot.point,null),MUTED);
                hit(x,ry,Math.max(0,keepX-x-wGt(40L)),wGt(32L),slot.point==null?slot.reason:slot.point.file().toString(),()->{if(slot.point!=null)choose(slot.point);else {message=slot.reason;OCx();}},slot.point);
                rowControl(g,f,keepX-wGt(40L),ry,wGt(32L),"▶",false,()->{if(slot.point!=null)choose(slot.point);});
                keepControl(g,f,keepX,ry,slot);
                rowControl(g,f,rtK()-margin()-wGt(8L)-createW,ry,createW,"+ Sampler",false,()->create(slot));
            }
            if(pack.slots.isEmpty()) label(g,f,left()+wGt(16L),top+wGt(96L),mapWidth(),"Add roles in Recipe to generate a pack",MUTED);
        }
        void keepControl(ijY g,iiG f,long x,long y,SamplePack.Slot slot) {
            fill(g,slot.keep?SZB.beI(49,73,65):SZB.beI(35,43,50),x,y+wGt(4L),wGt(32L),wGt(24L));
            hit(x,y,wGt(32L),wGt(32L),slot.keep?"Release Keep: "+slot.label():"Keep: "+slot.label(),()->{slot.keep=!slot.keep;OCx();},null);
            SZB tint=slot.keep?INDEXED:MUTED;
            // The open shackle extends two units farther right; center the complete icon.
            x-=wGt(slot.keep?0L:1L);
            fill(g,tint,x+wGt(9L),y+wGt(13L),wGt(14L),wGt(12L));
            fill(g,MAP,x+wGt(11L),y+wGt(15L),wGt(10L),wGt(8L));
            long offset=wGt(slot.keep?0L:4L);
            fill(g,tint,x+wGt(11L)+offset,y+wGt(7L),wGt(10L),wGt(2L));
            fill(g,tint,x+wGt(11L)+offset,y+wGt(7L),wGt(2L),wGt(7L));
            fill(g,tint,x+wGt(19L)+offset,y+wGt(7L),wGt(2L),wGt(7L));
        }
        void rowControl(ijY g,iiG f,long x,long y,long w,String title,boolean active,Runnable action) {
            fill(g,active?SZB.beI(49,73,65):SZB.beI(35,43,50),x,y+wGt(4L),w,wGt(24L));
            buttonCaption(g,f,x,y+wGt(4L),w,wGt(24L),title,TEXT);
            hit(x,y,w,wGt(32L),title,action,null);
        }
        void paintRecipeSummary(ijY g,iiG f) {
            label(g,f,wGt(32L),wGt(160L),wGt(192L),"PACK RECIPE",MUTED);
            long y=wGt(208L);
            for(int i=0;i<SamplePack.ROLES.size();i++) { label(g,f,wGt(32L),y,wGt(160L),SamplePack.ROLES.get(i).label(),MUTED);
                label(g,f,wGt(208L),y,wGt(32L),""+pack.recipe.counts[i],TEXT); y+=wGt(32L); }
            control(g,f,wGt(32L),y+wGt(32L),wGt(192L),"Edit recipe…",false,()->{draftRecipe=pack.recipe.copy();show("Recipe");});
            long footer=playerTop()-wGt(48L);
            if(footer>y+wGt(80L)) {
                label(g,f,wGt(32L),footer-wGt(16L),wGt(192L),pack.slots.stream().filter(s->s.keep).count()+" slots kept",INDEXED);
                control(g,f,wGt(32L),footer,wGt(192L),"Generate pack",true,()->generate(SamplePack.Mode.GENERATE));
            } else control(g,f,wGt(32L),y+wGt(72L),wGt(192L),"Generate pack",true,()->generate(SamplePack.Mode.GENERATE));
        }
        void paintPlayer(ijY g,iiG f) {
            long y=playerTop(); fill(g,SZB.beI(29,36,42),0,y,rtK(),Math.max(0,cBV()-y-wGt(32L)));
            String name=selected==null?"Select a sample to audition":selected.name();
            label(g,f,margin(),y+wGt(32L),wide()?wGt(352L):rtK()-2*margin(),name,TEXT);
            String metadata=selected==null?"Original indexed files":selected.kind().label+" · "+selected.formLabel()
                    +(selected.pitch()==null?"":" · "+selected.pitch().label());
            if(audio!=null && audio.error().isEmpty()) metadata+=" · "+Math.round(audio.rate()/1000.)+" kHz / "+audio.bits()+"-bit · "+audio.channels()+" ch";
            else if(selected!=null && selected.facts().get("rate")!=null) metadata+=" · "+Math.round(selected.facts().get("rate")/1000.)+" kHz"
                    +(selected.facts().get("bits")==null?"":" / "+selected.facts().get("bits").intValue()+"-bit");
            label(g,f,margin(),y+wGt(64L),wide()?wGt(352L):rtK()-2*margin(),metadata,MUTED);
            long controlsX=wide()?wGt(416L):margin(), controlsY=y+wGt(wide()?16L:tiny()?168L:144L);
            control(g,f,controlsX,controlsY,wGt(40L),panel.previewPlaying()?"Ⅱ":"▶",true,this::playPause);
            control(g,f,controlsX+wGt(48L),controlsY,wGt(40L),"■",false,this::stop);
            control(g,f,controlsX+wGt(96L),controlsY,wGt(40L),"↻",loop,()->{loop=!loop;OCx();});
            double beats=panel.previewDurationBeats(), head=paused?resumeBeat:Math.max(0,panel.playheadBeats());
            double fraction=Double.isFinite(beats)&&beats>0?Math.clamp(head/beats,0,1):0;
            double seconds=audio!=null&&Double.isFinite(audio.seconds())?audio.seconds():selected==null?0:SampleColumns.duration(selected);
            label(g,f,tiny()?margin():controlsX+wGt(160L),tiny()?y+wGt(152L):controlsY+wGt(21L),wGt(216L),String.format(java.util.Locale.ROOT,"%.3f / %.3f s",Double.isFinite(seconds)?seconds*fraction:0,Double.isFinite(seconds)?seconds:0),MUTED);
            var wave=waveBounds();
            long waveX=wave.x, waveY=wave.y, waveW=wave.width, waveH=wave.height;
            fill(g,SZB.beI(20,25,29),waveX,waveY,waveW,waveH);
            if(audio!=null && audio.peaks().length>0) {
                float[] peaks=audio.peaks();
                for(int i=0;i<peaks.length;i++) { double px=waveX+waveW*i/(double)peaks.length;
                    double h=Math.max(wGt(1L),peaks[i]*waveH*.9);fill(g,i/(double)peaks.length<fraction?SZB.beI(168,201,188):SZB.beI(89,111,118),px,waveY+(waveH-h)/2,Math.max(1,waveW/(double)peaks.length*.6),h); }
            } else if(selected!=null && selected.facts().waveform().length>0) {
                var peaks=selected.facts().waveform();
                for(int i=0;i<peaks.length;i++){double px=waveX+waveW*i/(double)peaks.length;double h=Math.max(1,peaks[i]*waveH*.9);
                    fill(g,INDEXED,px,waveY+(waveH-h)/2,Math.max(1,waveW/(double)peaks.length*.6),h);}
            } else label(g,f,waveX+wGt(8L),waveY+wGt(28L),waveW-wGt(16L),selected==null?"":audio==null?"Reading waveform…":audio.error(),MUTED);
            fill(g,TEXT,waveX+waveW*fraction,waveY,wGt(1L),waveH);
            hit(waveX,waveY,waveW,waveH,"Seek preview",()->{},null);
            long actionsX=wide()?rtK()-margin()-wGt(328L):tiny()?margin():rtK()-wGt(192L),actionsY=wide()?controlsY:y+wGt(tiny()?208L:144L);
            long actionW=tiny()?(rtK()-2*margin()-wGt(8L))/2:wGt(160L);
            control(g,f,actionsX,actionsY,actionW,"Find similar",true,()->{if(selected!=null)findSimilar(selected);});
            control(g,f,wide()?actionsX+wGt(168L):tiny()?actionsX+actionW+wGt(8L):actionsX,wide()||tiny()?actionsY:actionsY+wGt(40L),actionW,correctionBar.open?"Cancel correction":"Correct sample…",false,SampleMap.this::toggleCorrection);
            if(!wide()&&!tiny() && selected!=null) label(g,f,wGt(32L),y+wGt(208L),rtK()-wGt(256L),selected.file().getParent()==null?"":selected.file().getParent().toString(),MUTED);
            long gainX=wide()?wGt(800L):margin(),gainY=y+wGt(wide()?56L:tiny()?268L:244L),gainW=tiny()?rtK()-2*margin():wGt(wide()?160L:192L);
            fill(g,LINE,gainX,gainY,gainW,wGt(4L));
            double level=cueGain==null?.75:cueGain.getCurrentNormalizedValue();
            circle(g,INDEXED,gainX+gainW*level,gainY+wGt(2L),wGt(4L));
            label(g,f,gainX,gainY-wGt(8L),gainW,cueGain==null?"Cue gain":cueGain.getPopupNotificationValueText(),MUTED);
            hit(gainX,gainY-wGt(16L),gainW,wGt(32L),"Cue gain",()->{},null);
        }
        void paintFilters(ijY g,iiG f,long x,long y,long w,boolean modal) {
            if(!modal) {
                label(g,f,x,y+wGt(16L),w/2,"FILTERS",MUTED);
                control(g,f,x+w-wGt(56L),y,wGt(56L),"Reset",false,()->{filterBar.clear();requestSearch();});
                y+=wGt(64L);label(g,f,x,y,w,"SAMPLE TYPE",MUTED);y+=wGt(16L);
                control(g,f,x,y,w,"One-shot",filterBar.value.form()==Galaxy.Form.ONE_SHOT,()->filterBar.chooseForm(Galaxy.Form.ONE_SHOT));y+=wGt(40L);
                long half=(w-wGt(8L))/2;
                control(g,f,x,y,half,"Loop",filterBar.value.form()==Galaxy.Form.LOOP,()->filterBar.chooseForm(Galaxy.Form.LOOP));
                control(g,f,x+half+wGt(8L),y,half,"Uncertain",filterBar.value.form()==Galaxy.Form.UNKNOWN,()->filterBar.chooseForm(Galaxy.Form.UNKNOWN));
                y+=wGt(88L);label(g,f,x,y,w,"CATEGORY",MUTED);y+=wGt(16L);
                control(g,f,x,y,w,filterBar.value.category()==null?"All categories":filterBar.value.category().label,false,()->show("Category"));y+=wGt(56L);
                for(int i=0;i<categoryGroups.length;i++) {
                    var category=categoryGroups[i];long row=y;
                    circle(g,color(category==Filters.Category.DRUMS?Galaxy.Kind.KICK:category==Filters.Category.BASS?Galaxy.Kind.BASS:category==Filters.Category.TONAL?Galaxy.Kind.LEAD:Galaxy.Kind.FX),x+wGt(3L),row-wGt(4L),wGt(2L));
                    label(g,f,x+wGt(16L),row,w-wGt(64L),category.label,filterBar.value.category()==category?INDEXED:MUTED);
                    label(g,f,x+w-wGt(48L),row,wGt(48L),""+categoryCounts[i],MUTED);
                    hit(x,row-wGt(20L),w,wGt(24L),category.label,()->filterBar.chooseCategory(category),null);y+=wGt(24L);
                }
                y+=wGt(40L);label(g,f,x,y,w,"TONAL",MUTED);y+=wGt(16L);
                control(g,f,x,y,half,filterBar.value.root()==null?"Any note":Pitch.ROOTS.get(filterBar.value.root()),filterBar.value.root()!=null,()->show("Root"));
                control(g,f,x+half+wGt(8L),y,half,filterBar.value.mode()==null?"Any mode":filterBar.value.mode().label,false,()->show("Mode"));
                y+=wGt(64L);
                paintLength(g,f,x,y,w);return;
            }
            label(g,f,x,y+wGt(16L),w,"FILTERS",MUTED);
            control(g,f,x,y+wGt(32L),w,"Reset filters",false,()->{filterBar.clear();requestSearch();});
            y+=wGt(96L);
            label(g,f,x,y,w,"SAMPLE TYPE",MUTED); y+=wGt(16L);
            for(var form:Galaxy.Form.values()) { control(g,f,x,y,w,form.label,filterBar.value.form()==form,()->filterBar.chooseForm(form)); y+=wGt(40L); }
            y+=wGt(24L);
            control(g,f,x,y,w,filterBar.value.category()==null?"All categories":filterBar.value.category().label,false,()->show("Category")); y+=wGt(64L);
            control(g,f,x,y,w,filterBar.value.root()==null?"Any note / tonic":Pitch.ROOTS.get(filterBar.value.root()),false,()->show("Root")); y+=wGt(40L);
            control(g,f,x,y,w,filterBar.value.mode()==null?"Any mode":filterBar.value.mode().label,false,()->show("Mode")); y+=wGt(64L);
            paintLength(g,f,x,y,w);
        }
        void paintLength(ijY g,iiG f,long x,long y,long w) {
            var value=filterBar.value;
            label(g,f,x,y,w,"LENGTH",MUTED); y+=wGt(16L);
            control(g,f,x,y,w,"Min: "+(value.minLength()==0?"Any":String.format(java.util.Locale.ROOT,"%.2f s",value.minLength())),value.minLength()>0,()->cycleLength(true)); y+=wGt(40L);
            control(g,f,x,y,w,"Max: "+(!Double.isFinite(value.maxLength())?"Any":String.format(java.util.Locale.ROOT,"%.2f s",value.maxLength())),Double.isFinite(value.maxLength()),()->cycleLength(false));
            paintLengthTrack(g,x,y+wGt(48L),w);
        }
        void paintLengthTrack(ijY g,long x,long y,long w) {
            var value=filterBar.value;
            fill(g,LINE,x,y,w,wGt(4L));
            double low=value.minLength()==0?0:Math.clamp((Math.log10(value.minLength())+2)/5,0,1);
            double high=!Double.isFinite(value.maxLength())?1:Math.clamp((Math.log10(value.maxLength())+2)/5,0,1);
            fill(g,INDEXED,x+low*w,y,(high-low)*w,wGt(4L));
            circle(g,INDEXED,x+low*w,y+wGt(2L),wGt(5L));circle(g,INDEXED,x+high*w,y+wGt(2L),wGt(5L));
            lengthTracks.add(new Hit(x,y-wGt(12L),w,wGt(28L),"Length range",()->{},null,null,false));
        }
        void cycleLength(boolean minimum) {
            double[] values={0,.01,.05,.1,.25,.5,1,2,5,10,30,60,300,Double.POSITIVE_INFINITY};
            var v=filterBar.value;double current=minimum?v.minLength():v.maxLength();int i=0;
            while(i<values.length && values[i]!=current)i++;
            double next=values[(i+1)%values.length];
            if(minimum && !Double.isFinite(next))next=0;
            if(!minimum && next==0)next=.01;
            double min=minimum?next:v.minLength(),max=minimum?v.maxLength():next;
            if(min>max) { if(minimum)max=min;else min=max; }
            filterBar.change(new Filters(v.form(),v.category(),v.root(),v.mode(),min,max));
        }
        void paintOverlay(ijY g,iiG f) {
            // Overlay owns hit testing; underlying file drags and controls are blocked.
            hits.clear();lengthTracks.clear();fill(g,SZB.beI(12,16,19),0,wGt(64L),rtK(),cBV()-wGt(64L));
            modalW=Math.min(wGt(608L),rtK()-wGt(32L)); modalH=Math.min(wGt(800L),cBV()-wGt(96L));
            if(overlay.equals("Filters"))modalH=Math.min(modalH,wGt(184L+40L*Math.ceilDiv(8,filterColumns())));
            modalX=(rtK()-modalW)/2;modalY=wGt(80L);
            fill(g,MAP,modalX,modalY,modalW,modalH);
            label(g,f,modalX+wGt(24L),modalY+wGt(32L),modalW-wGt(96L),overlay,TEXT);
            control(g,f,modalX+modalW-wGt(56L),modalY+wGt(8L),wGt(32L),"×",false,()->{overlay=null;changed();});
            if(overlay.equals("Columns")) paintColumns(g,f);
            else if(overlay.equals("Recipe")) paintRecipe(g,f);
            else if(overlay.equals("Filters")) paintFilterModal(g,f);
            else if(overlay.equals("Projection")) {
                var layouts=List.of(MapLayout.CHARACTER,MapLayout.ENVELOPE,MapLayout.CLOUD);
                long y=modalY+wGt(64L);for(var item:layouts) {control(g,f,modalX+wGt(24L),y,modalW-wGt(48L),item.caption(),layout.equals(item),()->{overlay=null;changeLayout(item);changed();});y+=wGt(40L);}
                control(g,f,modalX+wGt(24L),y+wGt(16L),modalW-wGt(48L),"X: "+layout.x().label,false,()->changeLayout(new MapLayout(false,layout.x().next(),layout.y())));
                control(g,f,modalX+wGt(24L),y+wGt(56L),modalW-wGt(48L),"Y: "+layout.y().label,false,()->changeLayout(new MapLayout(false,layout.x(),layout.y().next())));
                control(g,f,modalX+wGt(24L),y+wGt(112L),modalW-wGt(48L),"Scrubbing: "+(scrubbing.getBoolValue()?"On":"Off"),scrubbing.getBoolValue(),()->{scrubbing.setBoolValue(!scrubbing.getBoolValue());OCx();});
            } else {
                var names=new ArrayList<String>();var actions=new ArrayList<Runnable>();
                names.add("Any"); actions.add(()->{if(overlay.equals("Category"))filterBar.chooseCategory(null);else if(overlay.equals("Root"))filterBar.chooseRoot(null);else filterBar.chooseMode(null);});
                if(overlay.equals("Category")) for(var c:Filters.Category.values()) {names.add(c.label);actions.add(()->filterBar.chooseCategory(c));}
                else if(overlay.equals("Root")) for(int i=0;i<Pitch.ROOTS.size();i++){int root=i;names.add(Pitch.ROOTS.get(i));actions.add(()->filterBar.chooseRoot(root));}
                else for(var m:Pitch.Mode.values()){names.add(m.label);actions.add(()->filterBar.chooseMode(m));}
                int capacity=(int)Math.max(1,(modalH-wGt(96L))/wGt(40L)); overlayScroll=Math.clamp(overlayScroll,0,Math.max(0,names.size()-capacity));
                for(int i=overlayScroll;i<Math.min(names.size(),overlayScroll+capacity);i++){var action=actions.get(i);control(g,f,modalX+wGt(24L),modalY+wGt(64L)+(i-overlayScroll)*wGt(40L),modalW-wGt(48L),names.get(i),false,()->{action.run();overlay=null;changed();});}
            }
        }
        void paintFilterModal(ijY g,iiG f) {
            var value=filterBar.value;
            var names=List.of("Reset filters","One-shot","Loop","Uncertain",
                    value.category()==null?"All categories":value.category().label,
                    value.root()==null?"Any note / tonic":Pitch.ROOTS.get(value.root()),
                    value.mode()==null?"Any mode":value.mode().label,
                    "Min length: "+(value.minLength()==0?"Any":String.format(java.util.Locale.ROOT,"%.2f s",value.minLength())),
                    "Max length: "+(!Double.isFinite(value.maxLength())?"Any":String.format(java.util.Locale.ROOT,"%.2f s",value.maxLength())));
            List<Runnable> actions=List.of(()->{filterBar.clear();requestSearch();},
                    ()->filterBar.chooseForm(Galaxy.Form.ONE_SHOT),()->filterBar.chooseForm(Galaxy.Form.LOOP),()->filterBar.chooseForm(Galaxy.Form.UNKNOWN),
                    ()->show("Category"),()->show("Root"),()->show("Mode"),()->cycleLength(true),()->cycleLength(false));
            control(g,f,modalX+modalW-wGt(152L),modalY+wGt(64L),wGt(128L),names.get(0),false,actions.get(0));
            label(g,f,modalX+wGt(24L),modalY+wGt(85L),modalW-wGt(200L),"Combine filters",MUTED);
            int columns=filterColumns(), rows=(int)Math.max(1,(modalH-wGt(168L))/wGt(40L));
            int totalRows=Math.ceilDiv(names.size()-1,columns);
            overlayScroll=Math.clamp(overlayScroll,0,Math.max(0,totalRows-rows));
            long cell=(modalW-wGt(48L)-wGt(8L)*(columns-1))/columns;
            int start=1+overlayScroll*columns;
            for(int i=start;i<Math.min(names.size(),start+rows*columns);i++) {
                boolean active=i>=1&&i<=3&&value.form()==(i==1?Galaxy.Form.ONE_SHOT:i==2?Galaxy.Form.LOOP:Galaxy.Form.UNKNOWN);
                int slot=i-start;
                control(g,f,modalX+wGt(24L)+(slot%columns)*(cell+wGt(8L)),modalY+wGt(112L)+(slot/columns)*wGt(40L),cell,names.get(i),active,actions.get(i));
            }
            paintLengthTrack(g,modalX+wGt(24L),modalY+modalH-wGt(32L),modalW-wGt(48L));
        }
        int filterColumns(){return (int)Math.clamp((modalW-wGt(40L))/wGt(136L),1,4);}
        void paintColumns(ijY g,iiG f) {
            label(g,f,modalX+wGt(24L),modalY+wGt(64L),modalW-wGt(48L),draftColumns.size()+" visible · Filename always stays visible",MUTED);
            int capacity=(int)Math.max(1,(modalH-wGt(208L))/wGt(32L));
            var all=java.util.Arrays.stream(SampleColumns.Column.values()).filter(c->c.label.toLowerCase(java.util.Locale.ROOT).contains(columnQuery.f_().toLowerCase(java.util.Locale.ROOT))).toList();
            overlayScroll=Math.clamp(overlayScroll,0,Math.max(0,all.size()-capacity));
            label(g,f,modalX+wGt(32L),modalY+wGt(100L),modalW-wGt(64L),columnQuery.f_().isEmpty()?"Search columns…":"",MUTED);
            hit(modalX+wGt(32L),wGt(160L),modalW-wGt(64L),wGt(28L),"Search columns",this::focusColumns,null);
            for(int i=overlayScroll;i<Math.min(all.size(),overlayScroll+capacity);i++) {
                var c=all.get(i);long x=modalX+wGt(24L),y=modalY+wGt(128L)+(i-overlayScroll)*wGt(32L),w=modalW-wGt(48L);
                boolean checked=draftColumns.contains(c);
                fill(g,checked?SZB.beI(33,47,45):SZB.beI(23,29,34),x,y,w,wGt(32L));
                fill(g,checked?INDEXED:LINE,x+wGt(12L),y+wGt(8L),wGt(16L),wGt(16L));
                fill(g,MAP,x+wGt(14L),y+wGt(10L),wGt(12L),wGt(12L));
                if(checked)fill(g,INDEXED,x+wGt(17L),y+wGt(13L),wGt(6L),wGt(6L));
                label(g,f,x+wGt(40L),y+wGt(21L),w-wGt(48L),c.label+(c==SampleColumns.Column.NAME?" (required)":""),TEXT);
                hit(x,y,w,wGt(32L),c.label,()->{if(c!=SampleColumns.Column.NAME){if(!draftColumns.remove(c))draftColumns.add(c);}OCx();},null);
            }
            long footerWidth=(modalW-wGt(56L))/2;
            control(g,f,modalX+wGt(24L),modalY+modalH-wGt(48L),footerWidth,"Restore defaults",false,()->{draftColumns=new ArrayList<>(SampleColumns.DEFAULT);restoreColumnWidths=true;OCx();});
            control(g,f,modalX+modalW-wGt(24L)-footerWidth,modalY+modalH-wGt(48L),footerWidth,"Apply",true,()->{columns.visible.clear();columns.visible.addAll(draftColumns);if(restoreColumnWidths)columns.widths.clear();restoreColumnWidths=false;columns.save();overlay=null;changed();});
        }
        void paintRecipe(ijY g,iiG f) {
            long x=modalX+wGt(24L),w=modalW-wGt(48L),top=modalY+wGt(64L);
            int capacity=(int)Math.max(1,(modalH-wGt(144L))/wGt(40L));int total=SamplePack.ROLES.size()+7;
            overlayScroll=Math.clamp(overlayScroll,0,Math.max(0,total-capacity));
            for(int i=overlayScroll;i<Math.min(total,overlayScroll+capacity);i++) {
                long y=top+(i-overlayScroll)*wGt(40L);int r=i;
                if(i==0) control(g,f,x,y,w,"Balanced starter · Restore role counts",false,()->{draftRecipe.counts=SamplePack.BALANCED.clone();OCx();});
                else if(i<=SamplePack.ROLES.size()) {
                    int role=i-1;label(g,f,x,y+wGt(21L),w-wGt(144L),SamplePack.ROLES.get(role).label(),TEXT);
                    control(g,f,x+w-wGt(136L),y,wGt(32L),"−",false,()->{draftRecipe.counts[role]=Math.max(0,draftRecipe.counts[role]-1);OCx();});
                    label(g,f,x+w-wGt(88L),y+wGt(21L),wGt(48L),""+draftRecipe.counts[role],TEXT);
                    control(g,f,x+w-wGt(32L),y,wGt(32L),"+",false,()->{draftRecipe.counts[role]=Math.min(16,draftRecipe.counts[role]+1);OCx();});
                } else if(i==11) control(g,f,x,y,w,"Source: "+(draftRecipe.source==null?"All indexed folders":draftRecipe.source),false,()->{
                    var roots=index.snapshot().folders();int pos=roots.indexOf(draftRecipe.source)+1;draftRecipe.source=pos>=roots.size()?null:roots.get(pos);OCx();});
                else if(i==12) control(g,f,x,y,w,"Type: "+(draftRecipe.form==null?"Any":draftRecipe.form.label),false,()->{draftRecipe.form=draftRecipe.form==null?Galaxy.Form.ONE_SHOT:draftRecipe.form==Galaxy.Form.ONE_SHOT?Galaxy.Form.LOOP:draftRecipe.form==Galaxy.Form.LOOP?Galaxy.Form.UNKNOWN:null;OCx();});
                else if(i==13) control(g,f,x,y,w,"Tonal root: "+(draftRecipe.root==null?"Any":Pitch.ROOTS.get(draftRecipe.root)),false,()->{draftRecipe.root=draftRecipe.root==null?0:draftRecipe.root==11?null:draftRecipe.root+1;OCx();});
                else if(i==14) control(g,f,x,y,w,"Format: "+(draftRecipe.extension.isEmpty()?"Any":draftRecipe.extension),false,()->{var formats=List.of("","wav","aiff","flac","mp3","ogg","m4a","wma");draftRecipe.extension=formats.get((formats.indexOf(draftRecipe.extension)+1)%formats.size());OCx();});
                else if(i==15) control(g,f,x,y,w,"Avoid duplicates: "+draftRecipe.avoidDuplicates,draftRecipe.avoidDuplicates,()->{draftRecipe.avoidDuplicates=!draftRecipe.avoidDuplicates;OCx();});
                else label(g,f,x,y+wGt(21L),w,"Keep slots survive every generation mode",MUTED);
            }
            long footerWidth=(w-wGt(8L))/2;
            control(g,f,x,modalY+modalH-wGt(48L),footerWidth,"Cancel",false,()->{overlay=null;changed();});
            control(g,f,x+w-footerWidth,modalY+modalH-wGt(48L),footerWidth,"Generate",true,()->{pack.recipe=draftRecipe.copy();overlay=null;generate(SamplePack.Mode.GENERATE);});
        }
        boolean handlesWheel(double x,double y) { return overlay!=null || page.equals("List") || page.equals("Pack"); }
        dty wheel() { return new dty(SampleMap.this) { @Override public void beI(dLl event) {
            int steps=event.beI();if(overlay!=null)overlayScroll=Math.max(0,overlayScroll+steps);
            else if(page.equals("List"))scroll=Math.max(0,scroll+steps*3);
            else packScroll=Math.max(0,Math.min(4096,packScroll+steps*32));OCx();
        }}; }
        dtt gesture(eqw button,double x,double y,eqv mods) {
            if(button!=eqw.beI)return null;
            for(var track:lengthTracks)if(x>=track.x-wGt(8L)&&x<=track.x+track.w+wGt(8L)&&y>=track.y&&y<track.y+track.h) {
                var v=filterBar.value;double low=v.minLength()==0?0:(Math.log10(v.minLength())+2)/5;
                double high=Double.isFinite(v.maxLength())?(Math.log10(v.maxLength())+2)/5:1;
                double at=(x-track.x)/track.w;boolean minimum=Math.abs(at-low)<Math.abs(at-high);
                return new dtt(){void move(double px){double fraction=Math.clamp((px-track.x)/track.w,0,1),seconds=Math.pow(10,fraction*5-2);
                    var value=filterBar.value;double min=minimum?(fraction==0?0:Math.min(seconds,value.maxLength())):value.minLength();
                    double max=minimum?value.maxLength():(fraction==1?Double.POSITIVE_INFINITY:Math.max(min,seconds));
                    filterBar.change(new Filters(value.form(),value.category(),value.root(),value.mode(),min,max));}
                    @Override public void beI(dLk event){move(event.wLf());}@Override public void beI(dLg event){move(event.wLf());super.beI(event);}};
            }
            if(overlay==null)for(var candidate:hits)if(candidate.tip.equals("Cue gain")&&x>=candidate.x-wGt(8L)&&x<=candidate.x+candidate.w+wGt(8L)&&y>=candidate.y&&y<candidate.y+candidate.h) {
                var track=candidate;return new dtt(){@Override public void beI(dLk event){gain((event.wLf()-track.x)/track.w);}
                    @Override public void beI(dLg event){gain((event.wLf()-track.x)/track.w);super.beI(event);}};
            }
            var wave=waveBounds();
            if(overlay==null && wave.contains(x,y)) {
                long start=wave.x, width=wave.width;
                return new dtt(){@Override public void beI(dLg event){seek((event.wLf()-start)/width);super.beI(event);}
                    @Override public void beI(dLk event){seek((event.wLf()-start)/width);}};
            }
            Hit target=null;for(int i=hits.size()-1;i>=0;i--)if(hits.get(i).contains(x,y)){target=hits.get(i);break;}
            if(target==null) {
                if(overlay==null)return null;
                return new dtt(){@Override public void beI(dLg event){if(x<modalX||x>=modalX+modalW||y<modalY||y>=modalY+modalH){overlay=null;changed();}super.beI(event);}};
            }
            Hit item=target;
            if(item.column!=null) {
                int startWidth=columns.width(item.column),initialX=(int)x;
                return new dtt(){boolean dragged;
                    @Override public void beI(dLk event){if(Math.abs(event.wLf()-x)>wGt(5L))dragged=true;
                        if(item.edge){columns.widths.put(item.column,Math.clamp(startWidth+(int)((event.wLf()-initialX)/wGt(1L)),item.column==SampleColumns.Column.FAVORITE?32:48,800));OCx();}}
                    @Override public void beI(dLg event){if(dragged&&!item.edge){
                        for(var other:List.copyOf(hits))if(other.column!=null&&!other.edge&&other.contains(event.wLf(),event.dvk())&&other.column!=item.column){
                            int destination=columns.visible.indexOf(other.column);if(destination>=0){columns.visible.remove(item.column);columns.visible.add(Math.min(destination,columns.visible.size()),item.column);}break;}
                    }else if(!dragged&&!item.edge)runAction(item.action);columns.save();OCx();super.beI(event);}
                    @Override public boolean jD_(){return true;}
                };
            }
            if(item.point!=null) return new dKo(){
                @Override public boolean jQ_(){return false;}
                @Override public String sCA(double px,double py,eqv m){return item.tip;}
                @Override public VcC Gef(double px,double py,eqv m){if(scrubbingActive(m)&&hovered!=item.point){hovered=item.point;audition(item.point);}return super.Gef(px,py,m);}
                @Override public void beI(dLg event){if(!XnJ()&&isClick(event,x,y)){if(mods.sCA()){pin(item.point);findSimilar(item.point);}else runAction(item.action);}super.beI(event);}
                @Override public void beI(epK event){if(panel.dragLibraryItems(List.of(new IndexHit(item.point.file().toFile(),item.point.name(),"samples")),event))stop();}
            };
            return new dtt(){@Override public String sCA(double px,double py,eqv m){return item.tip;}
                @Override public void beI(dLg event){if(isClick(event,x,y))runAction(item.action);super.beI(event);}};
        }
    }

    private enum Picker {
        CATEGORY(4), ROOT(6), MODE(4);
        final int columns;
        Picker(int columns) { this.columns = columns; }
    }

    private static final class FilterButton extends dBz {
        private String caption;
        private boolean selected;

        FilterButton(String caption, Runnable action) {
            this.caption = caption;
            sCA(ie(), byf);
            I_();
            sCA(action);
        }

        void caption(String next, boolean active) {
            if (caption.equals(next) && selected == active) return;
            caption = next;
            selected = active;
            OCx();
        }

        @Override public void beI(ijY graphics) {
            super.beI(graphics);
            if (rtK() <= 0 || cBV() <= 0) return;
            var font = kJ_().beI(fxI(), this);
            graphics.beI(font);
            String label = fitText(font, caption, rtK() - wGt(8L));
            double x = (rtK() - font.beI(label).BBg()) / 2;
            double y = (cBV() + font.beI().beI() - font.beI().Gef()) / 2;
            graphics.beI(x, y, label, Jej().getBoolValue() ? TEXT : MUTED);
            if (selected) fill(graphics, WARNING, wGt(4L), cBV() - wGt(3L), rtK() - wGt(8L), wGt(2L));
        }
    }

    private FilterButton filterButton(String caption, Runnable action) {
        var widget = new FilterButton(caption, action);
        IvP(widget);
        return widget;
    }

    private final class CorrectionBar {
        private final List<Galaxy.Form> forms = List.of(Galaxy.Form.LOOP, Galaxy.Form.ONE_SHOT, Galaxy.Form.UNKNOWN);
        private final List<FilterButton> types = new ArrayList<>();
        private final List<FilterButton> categories = new ArrayList<>();
        private final List<FilterButton> roots = new ArrayList<>();
        private final List<FilterButton> modes = new ArrayList<>();
        private final List<FilterButton> pickers = List.of(
                filterButton("Category", () -> choosePicker(Picker.CATEGORY)),
                filterButton("Note / tonic", () -> choosePicker(Picker.ROOT)),
                filterButton("Mode", () -> choosePicker(Picker.MODE)));
        private final FilterButton save = filterButton("Save corrections", SampleMap.this::saveCorrection);
        private SampleFeedback initial = SampleFeedback.AUTO;
        private SampleFeedback draft = initial;
        private Picker picker;
        private boolean open;

        CorrectionBar() {
            types.add(filterButton("Auto type", () -> chooseForm(null)));
            for (var form : forms) types.add(filterButton(form.label, () -> chooseForm(form)));
            categories.add(filterButton("Auto", () -> chooseCategory(null)));
            for (var category : Filters.Category.values()) {
                var kind = category == Filters.Category.DRUMS ? Galaxy.Kind.DRUMS : category.kind;
                if(kind==null)continue; // Broad browser groups are not correction labels.
                categories.add(filterButton(category.label, () -> chooseCategory(kind)));
            }
            categories.add(filterButton("Other", () -> chooseCategory(Galaxy.Kind.OTHER)));
            roots.add(filterButton("Auto", () -> chooseRoot(null)));
            roots.add(filterButton("No note", () -> chooseRoot(-1)));
            for (int i = 0; i < Pitch.ROOTS.size(); i++) {
                int root = i;
                roots.add(filterButton(Pitch.ROOTS.get(i), () -> chooseRoot(root)));
            }
            modes.add(filterButton("Auto", () -> chooseMode("")));
            modes.add(filterButton("No mode", () -> chooseMode(SampleFeedback.NO_MODE)));
            for (var mode : Pitch.Mode.values()) modes.add(filterButton(mode.label, () -> chooseMode(mode.name())));
        }

        private void chooseForm(Galaxy.Form form) {
            draft = new SampleFeedback(draft.category(), form, draft.root(), draft.mode());
            update();
        }

        private void chooseCategory(Galaxy.Kind kind) {
            draft = new SampleFeedback(kind, draft.form(), draft.root(), draft.mode());
            closePicker();
        }

        private void chooseRoot(Integer root) {
            draft = new SampleFeedback(draft.category(), draft.form(), root, draft.mode());
            closePicker();
        }

        private void chooseMode(String mode) {
            draft = new SampleFeedback(draft.category(), draft.form(), draft.root(), mode);
            closePicker();
        }

        private void choosePicker(Picker group) {
            picker = picker == group ? null : group;
            update();
        }

        private void closePicker() {
            picker = null;
            update();
        }

        private void update() {
            types.getFirst().caption("Auto type", draft.form() == null);
            for (int i = 0; i < forms.size(); i++) {
                var form = forms.get(i);
                types.get(i + 1).caption(form.label, draft.form() == form);
            }
            var category = draft.category();
            var root = draft.root();
            var mode = draft.mode();
            pickers.get(0).caption(category == null ? "Category" : category.label, picker == Picker.CATEGORY);
            pickers.get(1).caption(root == null ? "Note / tonic" : root < 0 ? "No note" : Pitch.ROOTS.get(root),
                    picker == Picker.ROOT);
            pickers.get(2).caption(mode.isEmpty() ? "Mode" : SampleFeedback.NO_MODE.equals(mode)
                    ? "No mode" : Pitch.Mode.valueOf(mode).label, picker == Picker.MODE);
            updateCorrectionControls();
            iL_();
            OCx();
        }

        private List<FilterButton> options(Picker group) {
            return switch (group) {
                case CATEGORY -> categories;
                case ROOT -> roots;
                case MODE -> modes;
            };
        }

        long height() {
            if (!open) return 0;
            int rows = picker == null ? 0 : Math.ceilDiv(options(picker).size(), picker.columns);
            return wGt(26L) * (3 + rows);
        }

        void layout(long bottom, long buttonHeight, long gap) {
            long step = wGt(26L), top = bottom - height();
            filterBar.layoutRow(types, 4, open, top, buttonHeight, gap, step);
            filterBar.layoutRow(pickers, 3, open, top + step, buttonHeight, gap, step);
            for (var group : Picker.values()) {
                filterBar.layoutRow(options(group), group.columns, open && picker == group, top + 2 * step,
                        buttonHeight, gap, step);
            }
            filterBar.layoutRow(List.of(save), 1, open, bottom - step, buttonHeight, gap, step);
        }
    }

    private final class FilterBar {
        private final FilterButton toggle = filterButton("Filters +", this::toggle);
        private final FilterButton reset = filterButton("Reset", () -> {
            clear();
            requestSearch();
        });
        private final List<Galaxy.Form> forms = List.of(Galaxy.Form.LOOP, Galaxy.Form.ONE_SHOT, Galaxy.Form.UNKNOWN);
        private final List<FilterButton> typeButtons = forms.stream()
                .map(item -> filterButton(item.label, () -> chooseForm(item))).toList();
        private final List<FilterButton> pickers = List.of(
                filterButton("Category", () -> open(Picker.CATEGORY)),
                filterButton("Note / tonic", () -> open(Picker.ROOT)),
                filterButton("Mode", () -> open(Picker.MODE)));
        private final List<FilterButton> categories = new ArrayList<>();
        private final List<FilterButton> roots = new ArrayList<>();
        private final List<FilterButton> modes = new ArrayList<>();
        private Filters value = Filters.ALL;
        private Picker picker;
        private boolean expanded;

        FilterBar() {
            categories.add(filterButton("Any", () -> chooseCategory(null)));
            for (var item : Filters.Category.values()) {
                categories.add(filterButton(item.label, () -> chooseCategory(item)));
            }
            roots.add(filterButton("Any", () -> chooseRoot(null)));
            for (int i = 0; i < Pitch.ROOTS.size(); i++) {
                int root = i;
                roots.add(filterButton(Pitch.ROOTS.get(i), () -> chooseRoot(root)));
            }
            modes.add(filterButton("Any", () -> chooseMode(null)));
            for (var item : Pitch.Mode.values()) modes.add(filterButton(item.label, () -> chooseMode(item)));
            updateCaptions();
        }

        Filters value() { return value; }

        private void toggle() {
            expanded = !expanded;
            picker = null;
            updateLayout();
        }

        private void open(Picker next) {
            picker = picker == next ? null : next;
            updateLayout();
        }

        private void chooseForm(Galaxy.Form item) {
            change(new Filters(value.form() == item ? null : item, value.category(), value.root(), value.mode(), value.minLength(), value.maxLength()));
        }

        private void chooseCategory(Filters.Category item) {
            change(new Filters(value.form(), item, value.root(), value.mode(), value.minLength(), value.maxLength()));
        }

        private void chooseRoot(Integer item) {
            change(new Filters(value.form(), value.category(), item, value.mode(), value.minLength(), value.maxLength()));
        }

        private void chooseMode(Pitch.Mode item) {
            change(new Filters(value.form(), value.category(), value.root(), item, value.minLength(), value.maxLength()));
        }

        private void change(Filters next) {
            value = next;
            picker = null;
            updateLayout();
            requestSearch();
        }

        void clear() {
            value = Filters.ALL;
            picker = null;
            updateLayout();
        }

        private void updateLayout() {
            updateCaptions();
            iL_();
            OCx();
        }

        private void updateCaptions() {
            int count = value.count();
            toggle.caption("Filters" + (count > 0 ? " " + count : "") + (expanded ? " -" : " +"), count > 0);
            reset.Jej().setBoolValue(count > 0);
            for (int i = 0; i < forms.size(); i++) {
                var item = forms.get(i);
                typeButtons.get(i).caption(item.label, value.form() == item);
            }
            pickers.get(0).caption(value.category() == null ? "Category" : value.category().label,
                    value.category() != null || picker == Picker.CATEGORY);
            pickers.get(1).caption(value.root() == null ? "Note / tonic" : Pitch.ROOTS.get(value.root()),
                    value.root() != null || picker == Picker.ROOT);
            pickers.get(2).caption(value.mode() == null ? "Mode" : value.mode().label,
                    value.mode() != null || picker == Picker.MODE);
        }

        long height() {
            if (!expanded) return 0;
            int extra = picker == null ? 0 : Math.ceilDiv(options(picker).size(), picker.columns);
            return (2 + extra) * wGt(26L);
        }

        private List<FilterButton> options(Picker group) {
            return switch (group) {
                case CATEGORY -> categories;
                case ROOT -> roots;
                case MODE -> modes;
            };
        }

        void layout(long left, long y, long buttonHeight, long gap) {
            long available = Math.max(0, padding() + mapWidth() - left - gap);
            long resetWidth = Math.min(wGt(57L), available / 2);
            toggle.beI(left, y, available - resetWidth, buttonHeight);
            reset.beI(left + available - resetWidth + gap, y, resetWidth, buttonHeight);
            long step = wGt(26L);
            long top = y - height();
            layoutRow(typeButtons, 3, expanded, top, buttonHeight, gap, step);
            layoutRow(pickers, 3, expanded, top + step, buttonHeight, gap, step);
            for (var group : Picker.values()) {
                layoutRow(options(group), group.columns, expanded && picker == group, top + 2 * step,
                        buttonHeight, gap, step);
            }
        }

        private void layoutRow(List<FilterButton> widgets, int columns, boolean shown, long top,
                               long buttonHeight, long gap, long step) {
            long free = Math.max(0, mapWidth() - gap * (columns - 1));
            for (int i = 0; i < widgets.size(); i++) {
                int col = i % columns;
                long x = col * free / columns + col * gap;
                long width = (col + 1) * free / columns - col * free / columns;
                var widget = widgets.get(i);
                if (shown) widget.beI(padding() + x, top + i / columns * step, width, buttonHeight);
                else widget.beI(0, 0, 0, 0);
            }
        }
    }

}
