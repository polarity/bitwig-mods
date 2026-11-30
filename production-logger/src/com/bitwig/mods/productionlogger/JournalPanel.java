package com.bitwig.mods.productionlogger;

import bitwig.obf.SZB; // Theme color.
import bitwig.obf.aCZ; // Window's project view.
import bitwig.obf.dLf; // Mouse press.
import bitwig.obf.dLg; // Mouse release.
import bitwig.obf.dLk; // Mouse move.
import bitwig.obf.dLn; // Scroll gesture.
import bitwig.obf.dUr; // Scroll container for the draft editor.
import bitwig.obf.doV; // Container widget.
import bitwig.obf.drf; // UI event loop.
import bitwig.obf.dsB; // Display-frame subscription.
import bitwig.obf.dtt; // Mouse gesture.
import bitwig.obf.dwF; // Widget.
import bitwig.obf.edN; // Native multiline text editor.
import bitwig.obf.eem; // Text editor model.
import bitwig.obf.eqv;
import bitwig.obf.eqw;
import bitwig.obf.xEo; // Local string value.
import bitwig.obf.zfc; // Native text field padding.
import bml.api.Bml;
import com.bitwig.base.geom.uXa;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.graphics.iiG;
import com.bitwig.graphics.ijY;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** Uses Bitwig's theme and UI queue. The display callback never reads the filesystem. */
final class JournalPanel extends doV {
    private static final Bml.Mod MOD = Bml.mod("production-logger");
    private static final long REFRESH = TimeUnit.MILLISECONDS.toNanos(120);
    private static final long ROW_HEIGHT = 20;
    private static final long NARROW_ROW_HEIGHT = 43;
    private static final long DRAFT_TOP = 80;
    private static final long DRAFT_HEIGHT = 92;

    private record Button(double x, double y, double width, double height, Runnable action) {
        boolean contains(double left, double top) {
            return left >= x && left < x + width && top >= y && top < y + height;
        }
    }

    private record Draft(CmH project, ProjectJournal.Take take, JournalNote.Range range,
                         ProjectJournal.Line edited, edN editor, dUr field) {}

    private final JournalView model = new JournalView();
    private final aCZ window;
    private final List<Button> buttons = new ArrayList<>();
    private dsB frames;
    private boolean subscribing;
    private boolean failed;
    private JournalView.Frame current;
    private CmH project;
    private long updatedAt;
    private int offset;
    private int visibleRows;
    private long rowHeight = ROW_HEIGHT;
    private double listTop;
    private ProjectJournal.Line anchor;
    private JournalNote.Range range;
    private Draft draft;
    private long confirmDelete;

    private JournalPanel(aCZ window) { this.window = window; }

    static JournalPanel create(aCZ window) {
        var panel = new JournalPanel(window);
        panel.qye();
        panel.I_();
        return panel;
    }

    @Override public uXa mM_() { return uXa.beI(); }
    @Override public uXa nk_() { return uXa.Gef(); }
    @Override public dwF neH() { return this; }

    @Override public void iL_() {
        if (draft != null) {
            long pad = wGt(10);
            draft.field().beI(pad, wGt(DRAFT_TOP), Math.max(0, rtK() - 2 * pad), wGt(DRAFT_HEIGHT));
        }
    }

    private void startFrames() {
        if (frames != null || subscribing || failed) return;
        subscribing = true;
        drf.EO().asyncExec(() -> {
            subscribing = false;
            if (frames == null && TUb()) frames = dsB.beI(frame -> {
                if (TUb()) refresh();
                else stopFrames();
            }, this);
        });
    }

    private void stopFrames() {
        if (frames == null) return;
        frames.beI();
        frames = null;
    }

    @Override public void iz_() {
        stopFrames();
        super.iz_();
    }

    private void refresh() {
        long now = System.nanoTime();
        if (updatedAt != 0 && now - updatedAt < REFRESH) return;
        updatedAt = now;
        try {
            CmH selected = window.cdX() instanceof CmH document ? document : null;
            if (project != selected) {
                closeDraft();
                resetSelection();
            }
            project = selected;
            var next = model.refresh(project);
            if (!next.equals(current)) {
                if (current == null || !Objects.equals(next.selected(), current.selected())) resetSelection();
                else if (offset > 0) offset += Math.max(0, next.lines().size() - current.lines().size());
                current = next;
                OCx();
            }
        } catch (RuntimeException | LinkageError failure) {
            failed = true;
            stopFrames();
            MOD.log("could not refresh the Production Logger panel", failure);
            OCx();
        }
    }

    @Override public void beI(ijY graphics) {
        startFrames();
        if (current == null && !failed) refresh();
        var font = kJ_().beI(fxI(), this);
        var text = mWG().beI(this);
        graphics.ZRB();
        try {
            graphics.beI(font);
            draw(graphics, font, text);
        } finally {
            graphics.jTs();
        }
    }

    private void draw(ijY g, iiG font, SZB text) {
        buttons.clear();
        double pad = wGt(10);
        double usable = rtK() - 2 * pad;
        if (usable <= 0) return;
        if (failed || current == null) {
            g.beI(pad, wGt(20), failed ? "Production Logger is unavailable." : "Loading Production Logger…", text);
            return;
        }
        var status = current.status();
        String state = status.failed() ? "Write failed" : status.recording() ? "Recording" :
                status.busy() ? "Logger busy" : "Ready";
        double statusWidth = font.beI(state).BBg();
        double projectWidth = usable - statusWidth - pad;
        g.beI(pad, wGt(19), fit(font, current.project(), projectWidth), text);
        g.beI(pad + usable - statusWidth, wGt(19), state, status.recording() ? SZB.beI("#e88c63") : text.beI(0.7f));

        double w = Math.min(wGt(88), (usable - wGt(10)) / 3);
        double x = pad;
        button(g, font, text, x, wGt(27), w, status.recording() ? "Stop" : "Start",
                project == null || status.busy() && !status.recording() ? null : this::toggleRecording);
        x += w + wGt(5);
        button(g, font, text, x, wGt(27), w, "Show Log", current.selected() == null || current.lines().isEmpty()
                ? null : () -> ProductionLogger.showLog(project, current.selected()));
        x += w + wGt(5);
        button(g, font, text, x, wGt(27), w, "Add Note", draft != null || project == null || current.selected() == null
                || current.lines().isEmpty() ? null : this::addNote);

        double start = wGt(60);
        var savedNote = selectedNote();
        if (draft == null && savedNote != null) {
            double actionWidth = Math.min(wGt(108), (usable - wGt(5)) / 2);
            button(g, font, text, pad, start, actionWidth, "Edit Note", () -> editNote(savedNote));
            button(g, font, text, pad + actionWidth + wGt(5), start, actionWidth,
                    confirmDelete == savedNote.sequence() ? "Confirm Delete" : "Delete Note",
                    () -> deleteNote(savedNote));
            start += wGt(27);
        }
        if (draft != null) {
            String target = draft.edited() != null ? "Editing note #" + draft.edited().sequence()
                    : draft.range() == null ? "Session note" : "Note on " + draft.range().label();
            g.beI(pad, start + wGt(12), fit(font, target, usable), text);
            g.Gef(pad, wGt(DRAFT_TOP), usable, wGt(DRAFT_HEIGHT));
            g.sCA(text.beI(0.06f));
            g.scr();
            double actionsY = wGt(DRAFT_TOP + DRAFT_HEIGHT + 6);
            double actionWidth = Math.min(wGt(88), (usable - wGt(5)) / 2);
            button(g, font, text, pad, actionsY, actionWidth, "Save Note",
                    draft.editor().ERa().isBlank() ? null : this::saveNote);
            button(g, font, text, pad + actionWidth + wGt(5), actionsY, actionWidth, "Cancel", this::closeDraft);
            start = actionsY + wGt(31);
        }
        if (!current.takes().isEmpty()) {
            drawSession(g, font, text, pad, usable, start);
            start += wGt(27);
        }
        List<ProjectJournal.Line> lines = current.lines();
        if (!lines.isEmpty() && draft == null) {
            String hint = range == null ? "Click an entry, Shift-click for a range"
                    : "Selected " + range.label() + "  ·  click to clear";
            g.beI(pad, start + wGt(12), fit(font, hint, usable), text.beI(0.65f));
            start += wGt(21);
        }
        listTop = start;
        if (lines.isEmpty()) {
            String empty = current.unreadable() ? "Could not read the log." : current.loading() ? "Loading…" : "No entries yet.";
            g.beI(pad, start + wGt(14), empty, text.beI(0.7f));
            return;
        }
        boolean narrow = usable < wGt(430);
        rowHeight = narrow ? NARROW_ROW_HEIGHT : ROW_HEIGHT;
        visibleRows = Math.max(0, (int) ((cBV() - start) / wGt(rowHeight)));
        scroll(0);
        var timeColor = text.beI(0.6f);
        double summaryX = pad + font.beI("00:00:00.000").BBg() + wGt(10);
        for (int row = 0; row < visibleRows && row + offset < lines.size(); row++) {
            var line = lines.get(lines.size() - 1 - offset - row);
            double top = start + row * wGt(rowHeight);
            if (range != null && range.contains(line.sequence())) {
                g.Gef(wGt(4), top, rtK() - wGt(8), wGt(rowHeight));
                g.sCA(text.beI(0.14f));
                g.scr();
            }
            if (narrow) {
                g.beI(pad, top + wGt(11), SessionFiles.timecode(line.elapsed()), timeColor);
                drawWrapped(g, font, text, pad, top + wGt(24), usable, line.summary());
            } else {
                double baseline = top + wGt(14);
                g.beI(pad, baseline, SessionFiles.timecode(line.elapsed()), timeColor);
                g.beI(summaryX, baseline, fit(font, line.summary(), rtK() - pad - summaryX), text);
            }
        }
    }

    private void drawWrapped(ijY g, iiG font, SZB text, double x, double baseline, double width, String summary) {
        String first = fit(font, summary, width);
        if (first.equals(summary) || first.isEmpty()) {
            g.beI(x, baseline, first, text);
            return;
        }
        int split = first.lastIndexOf(' ');
        if (split <= 0) split = first.length() - 1;
        if (split == 0) return;
        g.beI(x, baseline, summary.substring(0, split).stripTrailing(), text);
        g.beI(x, baseline + wGt(12), fit(font, summary.substring(split).stripLeading(), width), text);
    }

    private void drawSession(ijY g, iiG font, SZB text, double pad, double width, double y) {
        var takes = current.takes();
        int index = takes.indexOf(current.selected());
        double arrowWidth = wGt(24);
        button(g, font, text, pad, y, arrowWidth, "‹",
                draft != null || index <= 0 ? null : () -> choose(takes.get(index - 1)));
        button(g, font, text, pad + arrowWidth + wGt(4), y, arrowWidth, "›",
                draft != null || index < 0 || index + 1 >= takes.size() ? null : () -> choose(takes.get(index + 1)));
        if (index >= 0) {
            String label = takes.get(index).label() + "  ·  " + (index + 1) + " / " + takes.size();
            g.beI(pad + 2 * arrowWidth + wGt(11), y + wGt(15),
                    fit(font, label, width - 2 * arrowWidth - wGt(11)), text.beI(0.8f));
        }
    }

    private void button(ijY g, iiG font, SZB text, double x, double y, double w, String title, Runnable action) {
        double h = wGt(22);
        if (w <= 0) return;
        g.Gef(x, y, w, h);
        g.sCA(text.beI(action == null ? 0.045f : 0.13f));
        g.scr();
        String label = fit(font, title, w - wGt(4));
        g.beI(x + (w - font.beI(label).BBg()) / 2, y + (h + font.beI().beI()) / 2 - 1,
                label, action == null ? text.beI(0.45f) : text);
        if (action != null) buttons.add(new Button(x, y, w, h, action));
    }

    private void toggleRecording() {
        if (project == null) return;
        if (current.status().recording()) ProductionLogger.stop(project);
        else {
            model.select(null);
            offset = 0;
            ProductionLogger.start(project);
        }
    }

    private void choose(ProjectJournal.Take take) {
        model.select(take);
        resetSelection();
        updatedAt = 0;
        refresh();
    }

    private void resetSelection() {
        confirmDelete = 0;
        offset = 0;
        anchor = null;
        range = null;
    }

    private void selectLine(ProjectJournal.Line line, boolean extend) {
        confirmDelete = 0;
        if (line == null || !extend && range != null && range.contains(line.sequence())) {
            anchor = null;
            range = null;
        } else {
            if (!extend || anchor == null) anchor = line;
            range = anchor.sequence() <= line.sequence() ? new JournalNote.Range(anchor, line)
                    : new JournalNote.Range(line, anchor);
        }
        OCx();
    }

    private void addNote() {
        editNote(null);
    }

    private ProjectJournal.Line selectedNote() {
        if (current == null || range == null || range.first().sequence() != range.last().sequence()) return null;
        long sequence = range.first().sequence();
        return current.lines().stream().filter(line -> line.sequence() == sequence && line.comment() != null)
                .findFirst().orElse(null);
    }

    private void deleteNote(ProjectJournal.Line note) {
        if (!note.equals(selectedNote()) || project == null || current.selected() == null) return;
        if (confirmDelete == note.sequence()) {
            ProductionLogger.changeNote(project, current.selected(), note.sequence(), null);
            selectLine(null, false);
        } else {
            confirmDelete = note.sequence();
            OCx();
        }
    }

    private void editNote(ProjectJournal.Line edited) {
        drf.EO().asyncExec(() -> {
            if (draft != null || project == null || current.selected() == null || !TUb()) return;
            if (edited != null && !edited.equals(selectedNote())) return;
            try {
                openDraft(edited);
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                MOD.log("could not open the Production Logger note editor", failure);
                closeDraft();
            }
        });
    }

    private void openDraft(ProjectJournal.Line edited) {
        confirmDelete = 0;
        var value = new xEo(edited == null ? "" : edited.comment());
        var editor = edN.beI(new eem(value));
        editor.a_(zfc.beI());
        editor.Gef(zfc.beI());
        var field = dUr.Gef(editor);
        field.ymo(false);
        field.Hqm(false);
        draft = new Draft(project, current.selected(), range, edited, editor, field);
        value.addListener(event -> OCx());
        dvk(field);
        OCx();
        drf.EO().asyncExec(() -> {
            if (draft != null && draft.editor() == editor && TUb()) editor.jv_();
        });
    }

    private void saveNote() {
        var note = draft;
        if (note == null) return;
        String comment = note.editor().ERa().strip();
        if (comment.isEmpty()) return;
        closeDraft();
        if (note.edited() == null) {
            ProductionLogger.addNote(note.project(), note.take(), new JournalNote(comment, note.range()));
        } else if (!comment.equals(note.edited().comment())) {
            ProductionLogger.changeNote(note.project(), note.take(), note.edited().sequence(), comment);
        }
    }

    private void closeDraft() {
        if (draft == null) return;
        draft = null;
        dvk(null);
        OCx();
    }

    private void scroll(int delta) {
        if (current == null) return;
        int end = Math.max(0, current.lines().size() - visibleRows);
        offset = Math.clamp(offset + delta, 0, end);
    }

    @Override public dtt Gef(eqw button, double x, double y, eqv mods, int clicks) {
        if (button != eqw.beI) return null;
        for (Button candidate : buttons) {
            if (candidate.contains(x, y)) return new dtt() {
                @Override public void beI(dLg release) {
                    super.beI(release);
                    if (candidate.contains(release.wLf(), release.dvk())) candidate.action.run();
                }
                @Override public boolean jD_() { return true; }
            };
        }
        if (current == null || y < listTop - wGt(21)) return null;
        int row = y < listTop ? -1 : (int) ((y - listTop) / wGt(rowHeight));
        int index = current.lines().size() - 1 - offset - row;
        var line = row >= 0 && row < visibleRows && index >= 0 ? current.lines().get(index) : null;
        var selected = current.selected();
        return new dtt() {
            private int origin;
            private boolean dragged;
            @Override public void beI(dLf press) { origin = offset; }
            @Override public void beI(dLk move) {
                if (Math.abs(y - move.dvk()) >= wGt(4)) dragged = true;
                if (!dragged) return;
                scroll(origin + (int) ((y - move.dvk()) / wGt(rowHeight)) - offset);
                OCx();
            }
            @Override public void beI(dLg release) {
                super.beI(release);
                if (draft == null && !dragged && Objects.equals(selected, current.selected())) selectLine(line, mods.beI());
            }
            @Override public boolean jD_() { return true; }
        };
    }

    @Override public void beI(dLn gesture) {
        double dy = gesture.BZt();
        if (dy != 0) {
            scroll((int) Math.copySign(Math.max(1, Math.abs(dy) / wGt(rowHeight)), -dy));
            OCx();
        }
    }

    private static String fit(iiG font, String text, double width) {
        if (width <= 0) return "";
        if (font.beI(text).BBg() <= width) return text;
        String suffix = "…";
        if (font.beI(suffix).BBg() > width) return "";
        int low = 0, high = text.codePointCount(0, text.length());
        while (low + 1 < high) {
            int middle = (low + high) / 2;
            if (font.beI(text.substring(0, text.offsetByCodePoints(0, middle)) + suffix).BBg() <= width) low = middle;
            else high = middle;
        }
        return text.substring(0, text.offsetByCodePoints(0, low)) + suffix;
    }
}
