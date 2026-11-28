package com.bitwig.mods.multibuseq;

import bitwig.obf.aBW; // project view
import bitwig.obf.aDn; // floating/dockable dialog contract
import bitwig.obf.aoA; // native continuous value-atom knob
import bitwig.obf.dnF; // padded, painted panel
import bitwig.obf.eeY;
import bitwig.obf.dSK; // scroll view
import bitwig.obf.dWb; // row/column
import bitwig.obf.dNv; // standalone display preference knob
import bitwig.obf.dWc; // generic bounds-based container
import bitwig.obf.dWh; // channel color strip
import bitwig.obf.dns; // native property binding
import bitwig.obf.dpN; // UI queue
import bitwig.obf.dpx; // window dimensions
import bitwig.obf.dpy; // window position
import bitwig.obf.dtX; // native dialog
import bitwig.obf.dve; // widget
import bitwig.obf.dwf;
import bitwig.obf.dwg;
import bitwig.obf.dwh;
import bitwig.obf.foz;
import bitwig.obf.iok;
import bitwig.obf.rMe;
import bitwig.obf.Sxr; // fixed logical width, scaled by the native layout
import com.bitwig.base.geom.tfK;
import com.bitwig.flt.control_surface.values.ValueAtomParameterTarget;
import com.bitwig.flt.document.core.iface.pHd;
import com.bitwig.flt.document.core.master.g2L;
import com.bitwig.graphics.SYo;
import com.bitwig.ramona.core.uzc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicBoolean;

/** Project-wide selection of existing EQ-5 devices with Bitwig's own band gestures. */
final class EqWindow extends dtX implements aDn {
    record Choice(NativeModel.Bus bus, NativeModel.Equalizer eq, int position) {
        String label() { return bus.name() + " / " + eq.label() + " [" + position + "]"; }
    }
    final aBW owner;
    private final NativeModel model;
    private enum Page { EDITOR, EQS, LINKS }
    private Page page = Page.EDITOR;
    private UUID linkSource;
    private final dWb list = dWb.UNj(3), body = dWb.UNj(6), root = dWb.UNj(8);
    private final PlainText listTitle = new PlainText("Connected EQs");
    private final Map<UUID, FlatButton> rows = new HashMap<>();
    private FlatButton manage, links, bypassControl;
    private final AnalyzerControls analyzerControls;
    private double backgroundDim;
    private PlainText outputText, deviceText;
    private com.bitwig.flt.control_surface.values.RangedValueTarget outputValue, partnerValue;
    private String deviceCaption, partnerCaption;
    private double lastOutput, lastPartnerOutput;
    private final PanelStack stack = new PanelStack();
    private final Map<UUID, NativeCurves.Source> sources = new HashMap<>();
    private final Map<UUID, String> unavailable = new HashMap<>();
    private final Map<UUID, Choice> catalog = new LinkedHashMap<>();
    private List<UUID> trackOrder = List.of();
    private final HashSet<UUID> checked = new HashSet<>();
    private final PlainText status = new PlainText("");
    private TimerTask timer;
    private final AtomicBoolean tickPending = new AtomicBoolean();
    private UUID active; // device UUID: several EQs on one track are independent
    private String fingerprint = "", message = "";
    private String lastOverlayError, lastLinkError;
    private long lastSourceRefresh;
    private boolean disposed, refreshQueued;
    private final foz storageChanged = ignored -> queueRefresh();

    EqWindow(aBW owner, g2L project) {
        this.owner = owner; model = new NativeModel(project);
        zqN(); ((uzc) Txc()).setValue("Multi Bus EQ");
        var toolbar = dWb.IwV(6);
        toolbar.cfM(new PlainText("Multi Bus EQ", true), 1);
        var settings = MultiBusEq.MOD.settings();
        backgroundDim = Math.max(0, Math.min(100, settings.getInt("display.backgroundDim", 25))) / 100.0;
        var dimLabel = new PlainText("Dim  " + Math.round(backgroundDim * 100) + "%");
        dimLabel.a_(new Sxr(62));
        var dim = dNv.LzO();
        dim.a_(new Sxr(28)); dim.MRY(new Sxr(28)); dim.E3(0.5f);
        dim.z3I("Dim background spectra: 0% equally bright, 100% hidden");
        dim.hbP(backgroundDim);
        dim.dEI(event -> {
            backgroundDim = dim.iSl();
            dimLabel.text("Dim  " + Math.round(backgroundDim * 100) + "%");
            NativeCurves.backgroundLevel(sources.get(active), (float) (1 - backgroundDim));
        });
        dim.SQN(event -> settings.putInt("display.backgroundDim", (int) Math.round(backgroundDim * 100)));
        toolbar.HL(dimLabel); toolbar.HL(dim);
        analyzerControls = new AnalyzerControls(model, toolbar, this::safe);
        manage = button("EQs…", () -> show(page == Page.EQS ? Page.EDITOR : Page.EQS));
        links = button("Inverse Links…", () -> show(page == Page.LINKS ? Page.EDITOR : Page.LINKS));
        manage.a_(new Sxr(76)); links.a_(new Sxr(107));
        toolbar.HL(manage); toolbar.HL(links); root.HL(card(toolbar, 6, 44, 46, 48));
        var sidebar = dWb.UNj(6);
        sidebar.HL(listTitle);
        var scroll = dSK.MRY(list);
        list.a_(GraphSize.FILL); scroll.a_(GraphSize.FILL); scroll.MRY(GraphSize.FILL);
        sidebar.cfM(scroll, 1);
        var rail = card(sidebar, 6, 40, 43, 45);
        body.a_(GraphSize.FILL); body.MRY(GraphSize.FILL);
        stack.a_(GraphSize.FILL); stack.MRY(GraphSize.FILL);
        var editor = card(body, 8, 47, 50, 52);
        root.cfM(new Workspace(rail, editor), 1); root.HL(status);
        IwV((dve) card(root, 5, 33, 35, 37)); // select the content overload
        UNj(PEn().ycx()); vpw(false); Grk(true); H_();
        ProjectStorage.listen(project, storageChanged, true); refresh();
        timer = dpN.TVZ().cfM(() -> {
            if (tickPending.compareAndSet(false, true)) dpN.TVZ().asyncExec(this::tick);
        }, 16, 16);
    }
    private void tick() {
        try {
            if (disposed) return;
            analyzerControls.preview();
            long now = System.nanoTime();
            if (now - lastSourceRefresh >= 500_000_000L) {
                lastSourceRefresh = now;
                refreshSources();
            }
            if (page == Page.EDITOR && sources.containsKey(active)) {
                updateControls();
                var source = sources.get(active);
                if (NativeCurves.hasOverlays(source)) source.plot().jbi();
            }
        } catch (RuntimeException | LinkageError failure) {
            reportRefreshError(failure);
        } finally { tickPending.set(false); }
    }
    private void queueRefresh() {
        if (disposed || refreshQueued) return;
        refreshQueued = true;
        dpN.TVZ().runAtEndOfCurrentEvent(() -> { refreshQueued = false; if (!disposed) refresh(); });
    }
    private static dnF card(dve content, int padding, int red, int green, int blue) {
        var box = dnF.Hnt(content, padding);
        box.UNj(eeY.cfM("Multi Bus EQ surface", iok.cfM(red, green, blue)));
        return box;
    }
    private FlatButton button(String text, Runnable action) {
        return new FlatButton(text, () -> safe(action));
    }
    private void show(Page next) {
        page = next; linkSource = null;
        if (next == Page.EQS) {
            discover(model.connections(), true);
            fingerprint = "";
            refresh();
        } else { rebuildBody(); bindCurves(model.connections()); }
    }
    private void safe(Runnable action) {
        if (disposed) return;
        try { message = ""; action.run(); queueRefresh(); }
        catch (RuntimeException | LinkageError failure) {
            message = failure.getMessage() != null ? failure.getMessage() : failure.getClass().getSimpleName();
            status.text(message); MultiBusEq.MOD.log("Multi Bus EQ action failed", failure);
        }
    }
    private void discover(Connections connections, boolean all) {
        catalog.clear();
        checked.clear();
        for (var entry : connections.entries()) checked.add(entry.device());
        if (all || !checked.isEmpty()) {
            var buses = model.buses();
            trackOrder = buses.stream().map(NativeModel.Bus::id).toList();
            if (all) for (var bus : buses) remember(bus, model.equalizers(bus));
            else model.restore(buses, connections.entries(), this::remember);
        }
    }
    private void remember(NativeModel.Bus bus, List<NativeModel.Equalizer> eqs) {
        int index = 0;
        for (var eq : eqs) catalog.put(eq.id(), new Choice(bus, eq, ++index));
    }
    private void refresh() {
        if (disposed) return;
        try {
            var saved = model.connections();
            if (saved.entries().stream().anyMatch(e -> !catalog.containsKey(e.device()) && !checked.contains(e.device())))
                discover(saved, page == Page.EQS);
            var connections = saved.inProjectOrder(trackOrder);
            StringBuilder key = new StringBuilder(connections.encode());
            var available = new LinkedHashMap<UUID, Choice>();
            for (var entry : connections.entries()) {
                var choice = catalog.get(entry.device());
                if (choice != null && model.attached(choice.eq().model())) {
                    available.put(entry.device(), choice);
                    key.append(choice.eq().id()).append(System.identityHashCode(choice.eq().model()));
                }
            }
            if (!fingerprint.equals(key.toString())) {
                for (UUID id : new ArrayList<>(sources.keySet())) {
                    var source = sources.get(id);
                    if (!available.containsKey(id) || available.get(id).eq().model() != source.device()) removeSource(id);
                }
                for (var pair : available.entrySet()) {
                    if (sources.containsKey(pair.getKey())) { sources.get(pair.getKey()).color(pair.getValue().bus().color()); continue; }
                    try {
                        var source = NativeCurves.create(pair.getValue().eq().model(), pair.getValue().bus().color());
                        sources.put(pair.getKey(), source); unavailable.remove(pair.getKey()); stack.add(source.panel());
                    } catch (RuntimeException | LinkageError failure) {
                        unavailable.put(pair.getKey(), failure.getMessage() == null ? "Native EQ view unavailable" : failure.getMessage());
                        MultiBusEq.MOD.log("Could not bind EQ-5 native view", failure);
                    }
                }
                fingerprint = key.toString();
                analyzerControls.targets(available.values().stream().map(choice -> choice.eq().model()).toList());
                if (active == null || connections.entries().stream().noneMatch(e -> e.device().equals(active))) active = connections.entries().isEmpty() ? null : connections.entries().getFirst().device();
                rebuildList(connections); rebuildBody(); bindCurves(connections);
                var partners = new HashMap<UUID, com.bitwig.flt.document.core.master.device.AxS>();
                available.forEach((id, choice) -> partners.put(id, choice.eq().model()));
                ProjectStorage.runtime(model.project).bind(connections.links(), partners);
            }
            String failure = NativeCurves.failure(sources.get(active));
            UUID partner = connections.partner(active);
            String link = partner == null ? "" : " | Inverse: " + name(partner);
            String runtimeError = InverseLinks.error(model.project);
            lastOverlayError = failure; lastLinkError = runtimeError;
            status.text(!message.isEmpty() ? message : runtimeError != null ? runtimeError : unavailable.containsKey(active) ? unavailable.get(active) : failure != null ? failure
                    : connections.entries().isEmpty() ? "No EQs selected. Open EQs and click an existing EQ-5 to add it."
                    : connections.entries().size() + " EQs selected" + link + " | Shift-drag for fine adjustment");
        } catch (RuntimeException | LinkageError failure) {
            reportRefreshError(failure);
        }
    }
    private void reportRefreshError(Throwable failure) {
        status.text(failure.getMessage() == null ? "EQ view unavailable" : failure.getMessage());
        if (!failure.toString().equals(message)) { message = failure.toString(); MultiBusEq.MOD.log("Could not refresh EQ view", failure); }
    }
    private String name(UUID device) { return catalog.containsKey(device) ? catalog.get(device).label() : "Missing EQ " + device.toString().substring(0, 8); }
    private static void clear(dWb box) {
        for (Object child : new ArrayList<>(box.jm_())) if (child instanceof dve widget) { box.MJ(widget); widget.iy_(); }
    }
    private void removeSource(UUID id) {
        var source = sources.remove(id); source.close(); stack.MJ(source.panel()); source.panel().iy_();
    }
    private dWb colored(NativeModel.Bus bus, dve content) {
        var column = dWb.UNj(2);
        if (bus != null) {
            dWh strip = dWh.IwV(3L);
            var color = ((rMe) bus.nativeChannel().BDm()).Hnt(value -> NativeModel.displayColor((iok) value));
            dns.cfM((uzc) strip.QOl(), color); column.HL(strip);
        }
        column.HL(content); return column;
    }
    private void rebuildList(Connections connections) {
        clear(list); rows.clear();
        listTitle.text("Connected EQs   " + connections.entries().size());
        var counts = new HashMap<UUID, Integer>();
        for (var entry : connections.entries()) counts.merge(entry.track(), 1, Integer::sum);
        for (var entry : connections.entries()) {
            var choice = catalog.get(entry.device());
            String title = choice == null ? entry.name() : choice.bus().name();
            var row = button(title + (connections.partner(entry.device()) == null ? "" : "  ⇄"), () -> {
                active = entry.device(); show(Page.EDITOR);
            });
            String detail = choice == null || !model.attached(choice.eq().model()) ? "Missing EQ" : counts.get(entry.track()) > 1 ? choice.eq().label() + " [" + choice.position() + "]" : null;
            row.row(choice == null ? NativeModel.NEUTRAL : choice.bus().color(), detail);
            rows.put(entry.device(), row); list.HL(row);
        }
    }
    private void refreshSources() {
        analyzerControls.sync();
        if (!java.util.Objects.equals(lastOverlayError, NativeCurves.failure(sources.get(active)))
                || !java.util.Objects.equals(lastLinkError, InverseLinks.error(model.project))) queueRefresh();
        for (var item : rows.entrySet()) {
            var choice = catalog.get(item.getKey());
            if (choice == null) continue;
            boolean attached = model.attached(choice.eq().model());
            if (attached != (sources.containsKey(item.getKey()) || unavailable.containsKey(item.getKey()))) {
                if (!attached) unavailable.remove(item.getKey());
                queueRefresh();
            }
            if (!attached) continue;
            var color = choice.bus().color();
            item.getValue().stripe(color);
            var source = sources.get(item.getKey());
            if (source != null) { source.color(color); source.refreshReadouts(); }
        }
    }
    private void bindCurves(Connections connections) {
        sources.values().forEach(NativeCurves::unbind);
        var foreground = sources.get(active); stack.select(foreground == null ? null : foreground.panel()); stack.jbi();
        var background = new ArrayList<NativeCurves.Source>(); var spectra = new ArrayList<NativeCurves.Source>();
        for (var entry : connections.entries()) {
            var source = sources.get(entry.device()); if (source == null) continue;
            source.analyze(foreground != null && entry.spectrum() && page == Page.EDITOR);
            if (entry.spectrum()) spectra.add(source);
            if (entry.visible() && !entry.device().equals(active)) background.add(source);
        }
        if (foreground != null && page == Page.EDITOR) NativeCurves.bind(foreground, background, spectra, (float) (1 - backgroundDim));
    }
    private void rebuildBody() {
        bypassControl = null; outputValue = null; partnerValue = null;
        lastOutput = lastPartnerOutput = Double.NaN;
        outputText = null; deviceText = null;
        for (Object child : new ArrayList<>(body.jm_())) if (child instanceof dve widget) { body.MJ(widget); if (widget != stack) widget.iy_(); }
        manage.selected(page == Page.EQS); links.selected(page == Page.LINKS);
        rows.forEach((id, row) -> row.selected(id.equals(active) && page == Page.EDITOR));
        if (page == Page.EDITOR) {
            if (!sources.containsKey(active)) body.HL(new PlainText("Open EQs to select an available EQ-5."));
            else { editorHeader(catalog.get(active)); body.cfM(stack, 1.0f); }
            return;
        }
        var pageBody = dWb.UNj(6); pageBody.a_(GraphSize.FILL);
        var scroll = dSK.MRY(pageBody); scroll.a_(GraphSize.FILL); scroll.MRY(GraphSize.FILL);
        body.cfM(scroll, 1);
        if (page == Page.LINKS) { inverseOverview(pageBody); return; }
        pageBody.HL(new PlainText("Project EQs", true));
        pageBody.HL(new PlainText("Select an EQ-5 and choose its overlays."));
        var connected = model.connections();
        var entries = new HashMap<UUID, Connections.Entry>();
        for (var entry : connected.entries()) entries.put(entry.device(), entry);
        for (var choice : catalog.values()) {
            if (!model.attached(choice.eq().model())) continue;
            UUID id = choice.eq().id();
            var entry = entries.get(id);
            var select = button((entry == null ? "[ ] " : "[x] ") + choice.label(), () -> {
                model.toggle(choice.bus(), choice.eq()); if (entry == null) active = id;
            });
            pageBody.HL(colored(choice.bus(), selectionRow(select, id, entry)));
        }
        for (var entry : connected.entries()) if (!catalog.containsKey(entry.device()) || !model.attached(catalog.get(entry.device()).eq().model())) {
            UUID id = entry.device();
            var remove = button("[x] " + entry.name() + " / missing EQ · click to remove", () -> model.disconnect(id));
            pageBody.HL(selectionRow(remove, id, null));
        }
        if (catalog.isEmpty()) pageBody.HL(new PlainText("No EQ-5 devices found in this project."));
    }
    private dWb selectionRow(FlatButton select, UUID id, Connections.Entry entry) {
        var row = dWb.IwV(6);
        select.a_(GraphSize.FILL);
        row.cfM(select, 1.0f);
        row.HL(overlayButton("Curve", 74, entry != null, entry != null && entry.visible(), () -> model.visibility(id)));
        row.HL(overlayButton("Spectrum", 96, entry != null, entry != null && entry.spectrum(), () -> model.spectrum(id)));
        return row;
    }
    private FlatButton overlayButton(String label, int width, boolean enabled, boolean on, Runnable toggle) {
        var control = button(enabled ? label + (on ? " On" : " Off") : label, toggle);
        control.a_(new Sxr(width));
        control.nOs().setBoolValue(enabled);
        control.selected(enabled && on);
        return control;
    }
    private void editorHeader(Choice choice) {
        var header = dWb.IwV(6);
        var title = dWb.UNj(0);
        title.HL(new PlainText(choice.bus().name(), true));
        deviceCaption = choice.eq().label() + " [" + choice.position() + "]";
        deviceText = new PlainText(deviceCaption);
        title.HL(deviceText);
        title.E3(0.5f);
        header.cfM(title, 1);
        bypassControl = button("Bypass", this::bypass);
        bypassControl.a_(new Sxr(67)); header.HL(bypassControl);
        var atom = choice.eq().model().MRY("CONTENTS/OUTPUT_GAIN");
        if (atom != null) {
            var knob = aoA.tp2(); knob.Hnt(atom);
            knob.a_(new Sxr(32)); knob.MRY(new Sxr(32));
            knob.E3(0.5f);
            header.HL(knob);
            outputValue = ValueAtomParameterTarget.createForAtom(atom).getValueTarget();
            var values = dWb.UNj(0);
            values.a_(new Sxr(64));
            values.E3(0.5f);
            values.HL(new PlainText("Output")); outputText = new PlainText("");
            values.HL(outputText); header.HL(values);
        }
        var partner = catalog.get(model.connections().partner(active));
        if (partner != null) {
            var other = partner.eq().model().MRY("CONTENTS/OUTPUT_GAIN");
            if (other != null) {
                partnerValue = ValueAtomParameterTarget.createForAtom(other).getValueTarget();
                partnerCaption = partner.bus().name();
            }
        }
        var accent = colored(choice.bus(), dnF.Hnt(header, 8));
        body.HL(accent); updateControls();
    }
    private void updateControls() {
        if (bypassControl == null) return;
        var source = sources.get(active);
        if (source == null) return;
        boolean bypassed = !source.device().sgy().Grk();
        bypassControl.caption(bypassed ? "Bypassed" : "Bypass");
        bypassControl.selected(bypassed);
        if (outputValue != null && outputValue.getCurrentValue() != lastOutput) {
            lastOutput = outputValue.getCurrentValue();
            outputText.text(outputValue.createTruncatableStringForCurrentValue().get());
        }
        if (partnerValue != null && partnerValue.getCurrentValue() != lastPartnerOutput) {
            lastPartnerOutput = partnerValue.getCurrentValue();
            deviceText.text(deviceCaption + "   ⇄   " + partnerCaption + "   " + partnerValue.createTruncatableStringForCurrentValue().get());
        }
    }
    private void inverseOverview(dWb pageBody) {
        var connections = model.connections();
        pageBody.HL(new PlainText("Inverse Links", true));
        for (var pair : connections.links()) {
            var row = dWb.IwV(6);
            row.cfM(new PlainText(name(pair.first()) + "  ⇄  " + name(pair.second())), 1);
            var unlink = button("Unlink", () -> model.unlink(pair.first()));
            unlink.a_(new Sxr(72)); row.HL(unlink); pageBody.HL(row);
        }
        var available = connections.entries().stream().filter(e -> sources.containsKey(e.device())).toList();
        if (available.stream().noneMatch(e -> e.device().equals(linkSource))) linkSource = null;
        if (available.size() < 2) {
            pageBody.HL(new PlainText("Connect two EQs to create an inverse pair."));
            return;
        }
        pageBody.HL(new PlainText(linkSource == null ? "Choose the EQ to copy from." : "Mirror " + name(linkSource) + " into:"));
        for (var entry : available) {
            UUID id = entry.device();
            if (id.equals(linkSource)) continue;
            pageBody.HL(button(name(id), () -> {
                if (linkSource == null) { linkSource = id; rebuildBody(); }
                else { model.link(catalog.get(linkSource).eq(), catalog.get(id).eq()); linkSource = null; rebuildBody(); }
            }));
        }
        if (linkSource != null) pageBody.HL(button("Cancel", () -> { linkSource = null; rebuildBody(); }));
    }
    private void bypass() {
        var source = sources.get(active); if (source == null) return;
        var target = ValueAtomParameterTarget.createForAtom(source.device().sgy());
        model.transaction("Bypass Multi Bus EQ", () -> {
            target.startedAdjusting(false, true);
            try { var value = target.getValueTarget(); value.setCurrentValue(value.getCurrentValue() == 0 ? 1 : 0); }
            finally { target.finishedAdjusting(false, true); }
        });
    }
    @Override public pHd hUR() { return model.project; }
    @Override public void lB_() { }
    @Override public void FzB() { }
    @Override public dwf lx_() {
        var settings = MultiBusEq.MOD.settings(); return settings.get("window.x", null) == null ? super.lx_() : new dpy(settings.getInt("window.x", 0), settings.getInt("window.y", 0));
    }
    @Override public dwg ly_() {
        var settings = MultiBusEq.MOD.settings(); return new dpx(Math.max(760, settings.getInt("window.width", 1150)), Math.max(460, settings.getInt("window.height", 700)));
    }
    @Override public void cfM(dwh move) {
        super.cfM(move); var settings = MultiBusEq.MOD.settings(); settings.putInt("window.x", (int) move.zab()); settings.putInt("window.y", (int) move.qTC());
    }
    @Override public void MRY(dwh resize) {
        super.MRY(resize); var settings = MultiBusEq.MOD.settings(); settings.putInt("window.width", (int) resize.pvS()); settings.putInt("window.height", (int) resize.ASH());
    }
    @Override public void iy_() {
        if (!disposed) {
            disposed = true; if (timer != null) timer.cancel(); ProjectStorage.listen(model.project, storageChanged, false);
            analyzerControls.cancel();
            sources.values().forEach(NativeCurves.Source::close); model.close(); MultiBusEq.closed(this);
        }
        super.iy_();
    }
    /** Read-only native text without button styling or click handlers. */
    private static final class PlainText extends dve {
        private String text;
        private final boolean heading;
        PlainText(String text) { this(text, false); }
        PlainText(String text, boolean heading) {
            this.text = text; this.heading = heading; H_(); a_(GraphSize.FILL); E3(0.5f);
        }
        @Override public dve MJ() { return this; }
        @Override public dns UZr() { return this; }
        void text(String value) { if (!value.equals(text)) { text = value; jbi(); } }
        @Override public tfK iH_() { return new tfK(0, eLY(22L)); }
        @Override public tfK mL_() { return new tfK(0, eLY(22L)); }
        @Override public tfK nj_() { return new tfK(Long.MAX_VALUE, eLY(22L)); }
        @Override public void cfM(SYo graphics) {
            var font = kI_().cfM(MrC(), this); graphics.cfM(font);
            graphics.cfM(eLY(4L), (yiX() + font.cfM().cfM() - font.cfM().MRY()) / 2, FlatButton.fit(font, text, Sxo() - eLY(8)),
                    heading ? iok.cfM(244, 244, 241) : e3y().cfM(this));
        }
    }
    /** Native scroll views propagate their preferred width. Give the rail explicit bounds. */
    private static final class Workspace extends dWc {
        private final dve rail, editor;
        Workspace(dve rail, dve editor) {
            this.rail = rail; this.editor = editor;
            wIw(); SI(); H_(); HL(rail); HL(editor);
        }
        @Override public tfK iH_() { return new tfK(eLY(840), eLY(350)); }
        @Override public tfK mL_() { return new tfK(0, 0); }
        @Override public tfK nj_() { return new tfK(Long.MAX_VALUE, Long.MAX_VALUE); }
        @Override public void iK_() {
            long width = Math.min(eLY(180), Sxo());
            long start = Math.min(width + eLY(8), Sxo());
            rail.cfM(0, 0, width, yiX());
            editor.cfM(start, 0, Sxo() - start, yiX());
        }
    }
    /** Child bounds use device pixels; logical pvS/ASH sizes shrink twice on HiDPI. */
    private static final class PanelStack extends dWc {
        private dve active;
        PanelStack() { wIw(); SI(); H_(); }
        @Override public boolean iO_() { return true; } // structural containers otherwise skip their own paint
        void add(dve widget) { HL(widget); }
        void select(dve widget) { if (active != widget) { active = widget; oQi(); } }
        @Override public tfK iH_() { return mL_(); }
        @Override public tfK mL_() { return new tfK(eLY(200L), eLY(100L)); }
        @Override public tfK nj_() { return new tfK(Long.MAX_VALUE, Long.MAX_VALUE); }
        @Override public void cfM(SYo graphics) {
            graphics.Hnt(iok.cfM(0, 0, 0)); graphics.MRY(0, 0, Sxo(), yiX()); graphics.wGc();
        }
        @Override public void iK_() {
            for (Object item : jm_()) if (item instanceof dve child) child.cfM(0, child == active ? 0 : -1000000, Sxo(), yiX());
        }
    }
}
