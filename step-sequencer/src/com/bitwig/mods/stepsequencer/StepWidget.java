package com.bitwig.mods.stepsequencer;

import bitwig.obf.VJL; // native color
import bitwig.obf.bjf; // Detail Editor controller
import bitwig.obf.dJU; // mouse press
import bitwig.obf.dJW; // mouse release
import bitwig.obf.dKa; // mouse drag
import bitwig.obf.drm; // subscription to a window's display frames
import bitwig.obf.dse; // native mouse gesture
import bitwig.obf.dvm; // native widget
import bitwig.obf.dWx; // native row or column
import bitwig.obf.epe; // modifiers
import bitwig.obf.epf; // mouse button
import bml.api.Settings;
import bml.notifications.Notifications;
import bml.pianoroll.Edit;
import bml.pianoroll.Listening;
import bml.pianoroll.PianoRoll;
import bml.pianoroll.Refused;
import com.bitwig.base.geom.IqL; // widget size
import com.bitwig.base.sound.BkR; // native pitch names
import com.bitwig.graphics.NEs; // native drawing surface
import java.util.BitSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class StepWidget extends dvm {
    private static final VJL BACKGROUND = new VJL(0.117f, 0.121f, 0.128f, 1f);
    private static final VJL STRIP = new VJL(0.155f, 0.163f, 0.172f, 1f);
    private static final VJL CELL = new VJL(0.207f, 0.219f, 0.229f, 1f);
    private static final VJL BEAT = new VJL(0.252f, 0.263f, 0.272f, 1f);
    private static final VJL ACCENT = new VJL(0.98f, 0.59f, 0.30f, 1f);
    private static final VJL PLAYHEAD = new VJL(0.34f, 0.58f, 0.63f, 1f);
    private static final VJL ERASE = new VJL(0.95f, 0.36f, 0.32f, 1f);
    private static final long REFRESH_INTERVAL = 150_000_000L;
    private static final Settings SETTINGS = StepSequencer.MOD.settings();

    private final bjf editor;
    private final StepSequencer.View view;
    private RowLabels rowLabels;
    private StepGrid.Layout layout = new StepGrid.Layout(SETTINGS.getInt("columns", 16), SETTINGS.getInt("division", 16));
    private boolean follow = SETTINGS.getBoolean("follow", false);
    private EditorClip target;
    private List<StepGrid.Event<StepNote>> notes = List.of();
    private Parameter parameter = Parameter.VELOCITY;
    private int page;
    private int firstRow;
    private int playingColumn = -1;
    private CellGesture gesture;
    private LaneLengthGesture laneGesture;
    private drm frames;
    private Listening changes;
    private boolean subscribing;
    private long nextRefresh;

    private enum Parameter {
        VELOCITY("Velocity", 1, 127, 1),
        OFFSET("Offset", Integer.MIN_VALUE, Integer.MAX_VALUE, 12),
        LENGTH("Length", Integer.MIN_VALUE, Integer.MAX_VALUE, 8),
        REPEAT("Repeat", 1, 128, 8),
        PITCH("Pitch", 0, 127, 8),
        CHANCE("Chance", 0, 100, 1);

        final String label;
        final int min;
        final int max;
        final int pixelsPerUnit;

        Parameter(String label, int min, int max, int pixelsPerUnit) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.pixelsPerUnit = pixelsPerUnit;
        }

        int read(StepGrid.Event<StepNote> event) {
            return switch (this) {
                case VELOCITY -> StepGrid.velocity127(event.velocity());
                case REPEAT -> event.note().repeatCount();
                case CHANCE -> (int) Math.round(event.note().chance() * 100);
                case PITCH -> event.key();
                case OFFSET, LENGTH -> 0; // drag delta, so an existing off-grid value is preserved
            };
        }

        String display(int value) {
            return switch (this) {
                case CHANCE -> value + "%";
                case REPEAT -> value == 1 ? "Off" : Integer.toString(value);
                case PITCH -> BkR.vhT(value, true);
                default -> Integer.toString(value);
            };
        }

        boolean changesPlacement() {
            return this == OFFSET || this == LENGTH || this == PITCH;
        }

        StepGrid.Placement placement(StepGrid.Event<StepNote> note, double start, StepGrid.Range range, int value) {
            return switch (this) {
                case OFFSET -> StepGrid.offset(note, start, range, value);
                case LENGTH -> StepGrid.length(note, range, value);
                case PITCH -> new StepGrid.Placement(value, note.start(), note.end());
                default -> new StepGrid.Placement(note.key(), note.start(), note.end());
            };
        }

        String displayPlacement(StepGrid.Placement placement, double start, double step) {
            return switch (this) {
                case OFFSET -> "+" + Math.clamp(Math.round((placement.start() - start) / step * 100), 0, 99) + "%";
                case LENGTH -> String.format(java.util.Locale.ROOT, "%.2f step", (placement.end() - placement.start()) / step);
                case PITCH -> display(placement.key());
                default -> throw new IllegalStateException();
            };
        }

        void apply(StepNote note, int value) {
            switch (this) {
                case VELOCITY -> PianoRoll.edit("Set Step Velocity").setVelocity(note.note(), value / 127.0).apply();
                case REPEAT -> note.setRepeatCount(value);
                case CHANCE -> note.setChance(value);
                case OFFSET, LENGTH, PITCH -> throw new IllegalStateException();
            }
        }
    }

    private static final Parameter[] PARAMETERS = Parameter.values();

    StepWidget(bjf editor, StepSequencer.View view) {
        this.editor = editor;
        this.view = view;
    }

    @Override public IqL mL_() { return IqL.vhT(); }
    @Override public IqL nj_() { return IqL.E3I(); }
    @Override public dvm Xzi() { return this; }

    void mountRowLabels(dWx sidebar) {
        rowLabels = new RowLabels();
        rowLabels.H_();
        rowLabels.eHZ(false);
        sidebar.vhT(rowLabels, 1f);
    }

    void setVisible(boolean visible) {
        eHZ(visible);
        if (rowLabels != null) {
            rowLabels.eHZ(visible);
        }
    }

    void deactivate() {
        gesture = null;
        playingColumn = -1;
        if (frames != null) {
            frames.vhT();
            frames = null;
        }
        if (changes != null) {
            changes.stop();
            changes = null;
        }
        nextRefresh = 0;
    }

    @Override
    public void iy_() {
        deactivate();
        super.iy_();
    }

    private void watch() {
        if (frames != null || subscribing) {
            return;
        }
        subscribing = true;
        PianoRoll.later(() -> {
            subscribing = false;
            if (frames == null && view.active.getBoolValue() && NhY()) {
                changes = PianoRoll.onChange(() -> nextRefresh = 0);
                frames = drm.vhT(frame -> {
                    if (!view.active.getBoolValue() || !NhY()) {
                        deactivate();
                    } else {
                        if (System.nanoTime() - nextRefresh >= 0) {
                            refresh();
                        }
                        updatePlayhead(frame.HEY());
                    }
                }, this);
                refresh();
            }
        });
    }

    private void updatePlayhead(long frameTime) {
        int column = -1;
        if (target != null) {
            double beat = target.playbackBeat(editor, frameTime);
            if (target.loops() != null) {
                column = Double.isFinite(beat) && beat >= target.loopOrigin()
                        ? (int) ((beat - target.loopOrigin()) / grid().step()) : -1;
            } else {
                int playingPage = target.range().playbackPage(beat);
                if (follow && gesture == null && playingPage >= 0 && playingPage != page) {
                    showPage(playingPage);
                }
                if (target != null) {
                    column = target.range().playbackColumn(page, beat);
                }
            }
        }
        if (column != playingColumn) {
            playingColumn = column;
            msa();
        }
    }

    private void refresh() {
        nextRefresh = System.nanoTime() + REFRESH_INTERVAL;
        try {
            EditorClip current = EditorClip.read(editor, layout);
            boolean clipChanged = target == null ? current != null
                    : current == null || !target.clip().equals(current.clip());
            if (gesture != null && !gesture.matches(current)) {
                gesture = null;
                msa();
            }
            if (clipChanged) {
                playingColumn = -1;
                page = 0;
            }
            if (laneGesture != null && !laneGesture.source.equals(current)) laneGesture.cancel();
            if (clipChanged) {
                firstRow = current != null && current.chromatic() ? 63 : 0;
            }
            if (current != null) {
                page = Math.min(page, current.range().pages() - 1);
                firstRow = Math.min(firstRow, maxFirstRow(current));
            }
            List<StepGrid.Event<StepNote>> currentNotes = current == null ? List.of() : current.notes(
                    current.range().beat(page, 0), current.range().pageEnd(page));
            if (!Objects.equals(target, current) || !notes.equals(currentNotes)) {
                target = current;
                notes = currentNotes;
                msa();
                repaintRowLabels();
            }
        } catch (RuntimeException | LinkageError failure) {
            deactivate();
            target = null;
            notes = List.of();
            StepSequencer.MOD.log("Could not read the active clip", failure);
        }
    }

    private double labels() { return rowLabels == null ? Math.min(cLM(156), lWC() * 0.33) : 0; }
    private StepGrid.Layout grid() { return target == null ? layout : target.range().layout(); }
    private double column() { return (lWC() - labels()) / grid().columns(); }
    private double pageControlsWidth() { return Math.min(cLM(126), lWC() * 0.42); }
    private double gridControlWidth() { return Math.min(cLM(55), (lWC() - pageControlsWidth()) / 5); }
    private double rowHeight() { return Math.max(cLM(20), Math.min(cLM(42), column() * 0.70)); }
    private double top() { return cLM(48); }
    private double bottom() { return Math.max(top(), FeQ() - cLM(25)); }
    private double tabStart() {
        return rowLabels == null ? Math.max(cLM(65), Math.min(labels() + cLM(3), lWC() - PARAMETERS.length * cLM(52))) : cLM(3);
    }
    private double tabWidth() { return Math.min(cLM(70), Math.max(1, (lWC() - tabStart()) / PARAMETERS.length)); }
    private int visibleRows() { return Math.max(1, (int) Math.ceil((bottom() - top()) / rowHeight())); }
    private int maxFirstRow(EditorClip clip) { return Math.max(0, clip.rows().size() - visibleRows()); }
    private int displayedRows() { return Math.min(target.rows().size() - firstRow, visibleRows()); }
    private double rowTop(int row) { return top() + row * rowHeight(); }
    private double rowBodyHeight(double y) { return Math.min(rowHeight() - cLM(2), bottom() - y); }

    private int cellAt(double x, double y) {
        int row = firstRow + (int) Math.floor((y - top()) / rowHeight());
        if (x < labels() || x >= lWC() || y < top() || y >= bottom() || row >= target.rows().size()) {
            return -1;
        }
        int column = Math.min(grid().columns() - 1, (int) ((x - labels()) / column()));
        return stepOnPage(column) >= lane(target.rows().get(row).key()).steps() && target.loops() != null ? -1 : row * grid().columns() + column;
    }

    private LaneLoops.Key laneKey(int key) { return new LaneLoops.Key(target.channel(), key); }

    private LaneLoops.Lane lane(int key) {
        LaneLoops.Key laneKey = laneKey(key);
        if (laneGesture != null && laneGesture.key.equals(laneKey)) {
            return new LaneLoops.Lane(laneGesture.steps, laneGesture.original.reverse());
        }
        return target.loops() == null ? new LaneLoops.Lane(target.baseSteps(), false) : target.loops().lane(laneKey);
    }

    private int stepOnPage(int column) { return page * grid().columns() + column; }

    @Override
    public void vhT(NEs graphics) {
        if (!view.active.getBoolValue()) {
            return;
        }
        watch();
        graphics.aAX();
        try {
            graphics.vhT(kI_().vhT(ZyT(), this));
            VJL text = Pby().vhT(this);
            rectangle(graphics, 0, 0, lWC(), FeQ(), BACKGROUND);
            rectangle(graphics, 0, 0, lWC(), cLM(26), STRIP);
            if (target == null) {
                graphics.vhT(cLM(9), cLM(45), "Open a single editable MIDI clip to use Steps.", text);
                return;
            }
            paintControls(graphics, text);
            if (playingColumn >= 0 && target.loops() == null) {
                rectangle(graphics, labels() + playingColumn * column(), cLM(44), column() - cLM(2), cLM(2), PLAYHEAD);
            }
            paintGrid(graphics, text);
        } finally {
            graphics.UlY();
        }
    }

    private void paintControls(NEs graphics, VJL text) {
        double width = gridControlWidth();
        boolean lanes = target.loops() != null;
        headerButton(graphics, 0, width, grid().columns() + " st", !lanes, text);
        headerButton(graphics, width, width, "1/" + grid().division(), !lanes, text);
        double right = lWC() - pageControlsWidth();
        headerButton(graphics, 2 * width, width, "Follow", !lanes && follow, text);
        int fixedBeats = lanes ? target.loops().fixedBeats() : 0;
        String mode = switch (fixedBeats) {
            case 0 -> "Full Cycle";
            case LaneLoops.PATTERN_LENGTH -> "Pattern Length";
            default -> fixedBeats + " Beats";
        };
        headerButton(graphics, 3 * width, 2 * width, mode, true, text);
        double arrow = Math.min(cLM(26), pageControlsWidth() / 4);
        headerButton(graphics, right, arrow, "‹", page > 0, text);
        if (pageControlsWidth() >= cLM(75)) {
            String position = (page + 1) + " / " + target.range().pages();
            if (lanes && target.range().pages() == 1) {
                position = java.math.BigDecimal.valueOf(target.loopDuration()).stripTrailingZeros().toPlainString() + " beats";
            }
            graphics.vhT(right + arrow + cLM(4), cLM(17), position, text);
        }
        headerButton(graphics, lWC() - arrow, arrow, "›", page + 1 < target.range().pages(), text);
        for (int column = 0; column < grid().columns(); column += grid().beatInterval()) {
            graphics.vhT(labels() + column * column() + cLM(3), cLM(41), Integer.toString(column + 1), text.vhT(0.6f));
        }
        rectangle(graphics, 0, bottom(), lWC(), cLM(25), STRIP);
        if (rowLabels == null) {
            paintRowButtons(graphics, text, bottom());
        }
        for (Parameter tab : PARAMETERS) {
            double x = tabStart() + tab.ordinal() * tabWidth();
            boolean selected = parameter == tab;
            rectangle(graphics, x, bottom() + cLM(3), tabWidth() - cLM(2), cLM(18), selected ? BEAT : CELL);
            if (selected) {
                rectangle(graphics, x, bottom() + cLM(20), tabWidth() - cLM(2), cLM(1), ACCENT);
            }
            graphics.vhT(x + cLM(7), bottom() + cLM(16), tab.label, text.vhT(selected ? 1f : 0.72f));
        }
        if (gesture != null && gesture.dragged) {
            graphics.vhT(tabStart() + PARAMETERS.length * tabWidth() + cLM(8), bottom() + cLM(16),
                    gesture.display(), text);
        }
    }

    private void headerButton(NEs graphics, double x, double width, String label, boolean enabled, VJL text) {
        rectangle(graphics, x + cLM(2), cLM(4), width - cLM(4), cLM(18), CELL);
        if (width >= cLM(8 + label.length() * 6)) {
            graphics.vhT(x + cLM(5), cLM(17), label, text.vhT(enabled ? 1f : 0.45f));
        }
    }

    private void button(NEs graphics, double x, double y, String label, boolean enabled, VJL text) {
        rectangle(graphics, x, y, cLM(25), cLM(18), CELL);
        graphics.vhT(x + cLM(9), y + cLM(13), label, text.vhT(enabled ? 1f : 0.3f));
    }

    private void paintRowButtons(NEs graphics, VJL text, double y) {
        button(graphics, cLM(5), y + cLM(3), "↑", firstRow > 0, text);
        button(graphics, cLM(34), y + cLM(3), "↓", firstRow < maxFirstRow(target), text);
    }

    private void paintRowLabel(NEs graphics, EditorClip.Row pitch, double width, double y, double height, VJL text) {
        rectangle(graphics, 0, y, width, height, STRIP);
        double controls = laneControlsStart(width);
        int limit = (int) ((controls - cLM(6)) / Math.max(1, cLM(6)));
        if (height >= cLM(15) && limit >= 2) {
            String name = pitch.name();
            if (name.length() > limit) {
                name = name.substring(0, limit - 1).stripTrailing() + "…";
            }
            graphics.vhT(cLM(8), y + height * 0.5 + cLM(4), name, text);
        }
        if (height >= cLM(15)) {
            var lane = lane(pitch.key());
            double labelY = y + height * 0.5 + cLM(4);
            graphics.vhT(controls + cLM(4), labelY, Integer.toString(lane.steps()), text);
            graphics.vhT(width - cLM(15), labelY, lane.reverse() ? "←" : "→", text);
        }
    }

    private void paintGrid(NEs graphics, VJL text) {
        VJL color = target.color() == null || target.color().Dvd() == 0f ? ACCENT : target.color().vhT();
        int rows = displayedRows();
        for (int row = 0; row < rows; row++) {
            EditorClip.Row pitch = target.rows().get(firstRow + row);
            double y = rowTop(row);
            double height = rowBodyHeight(y);
            if (height <= 0) {
                break;
            }
            if (rowLabels == null) {
                paintRowLabel(graphics, pitch, labels() - cLM(2), y, height, text);
            }
            var lane = lane(pitch.key());
            int playingStep = playingColumn < 0 || target.loops() == null ? playingColumn : lane.patternStep(playingColumn) - page * grid().columns();
            for (int column = 0; column < grid().columns(); column++) {
                paintCell(graphics, pitch, (firstRow + row) * grid().columns() + column,
                        y, height, target.loops() == null && laneGesture == null || stepOnPage(column) < lane.steps(), playingStep, color, text);
            }
        }
    }

    private void paintCell(NEs graphics, EditorClip.Row row, int index, double y, double height,
                           boolean enabled, int playingStep, VJL color, VJL text) {
        int column = index % grid().columns();
        double x = labels() + column * column();
        double width = Math.max(0, column() - cLM(2));
        double start = target.range().beat(page, column);
        double end = target.range().cellEnd(start);
        if (end <= start) {
            rectangle(graphics, x, y, width, height, STRIP);
            return;
        }
        StepGrid.Cell<StepNote> cell = StepGrid.cell(notes, row.key(), target.channel(), start, end);
        rectangle(graphics, x, y, width, height, column % grid().beatInterval() == 0 ? BEAT : CELL);
        if (column == playingStep) {
            rectangle(graphics, x, y, width, height, PLAYHEAD.vhT(0.36f));
        }
        boolean pending = gesture != null && gesture.pending.get(index);
        if (cell.starts() > 0) {
            rectangle(graphics, x, y, width, height, color.vhT(0.45f));
            if (cell.note() == null) {
                graphics.vhT(x + cLM(4), y + Math.min(height - 1, cLM(15)), Integer.toString(cell.starts()), text);
            } else {
                boolean dragging = gesture != null && gesture.dragged && gesture.origin == index;
                StepNote note = cell.note().note();
                double velocity = dragging && parameter == Parameter.VELOCITY ? gesture.value / 127.0 : cell.note().velocity();
                double chance = dragging && parameter == Parameter.CHANCE ? gesture.value / 100.0 : note.chance();
                double fill = height * (parameter == Parameter.CHANCE ? chance : velocity);
                fill = Math.min(height, Math.max(cLM(2), fill));
                rectangle(graphics, x, y + height - fill, width, fill, color);
                int repeats = dragging && parameter == Parameter.REPEAT ? gesture.value : note.repeatCount();
                paintRepeats(graphics, x, y, width, height, repeats);
                if (height >= cLM(15) && width >= cLM(34)) {
                    String label = null;
                    if (parameter == Parameter.CHANCE) {
                        label = Parameter.CHANCE.display((int) Math.round(chance * 100));
                    } else if (parameter.changesPlacement()) {
                        int value = dragging ? gesture.value : parameter.read(cell.note());
                        StepGrid.Placement placement = parameter.placement(cell.note(), start, target.range(), value);
                        label = parameter.displayPlacement(placement, start, grid().step());
                    }
                    if (label != null) {
                        graphics.vhT(x + cLM(5), y + cLM(13), label, text);
                    }
                }
            }
        } else if (pending && !gesture.erase) {
            double fill = height * gesture.source.velocity();
            rectangle(graphics, x, y, width, height, color.vhT(0.45f));
            rectangle(graphics, x, y + height - fill, width, fill, color.vhT(0.85f));
        } else if (cell.continuation()) {
            rectangle(graphics, x, y + height * 0.45, width, height * 0.16, color.vhT(0.55f));
        }
        boolean erasing = gesture != null && cell.note() != null && cell.note().equals(gesture.erased.get(index));
        if (erasing || column == playingStep && cell.starts() > 0) {
            VJL outline = erasing ? ERASE : text;
            if (erasing) {
                rectangle(graphics, x, y, width, height, BACKGROUND.vhT(0.55f));
            }
            double edge = Math.min(cLM(2), Math.min(width, height) / 2);
            rectangle(graphics, x, y, width, edge, outline);
            rectangle(graphics, x, y + height - edge, width, edge, outline);
            rectangle(graphics, x, y, edge, height, outline);
            rectangle(graphics, x + width - edge, y, edge, height, outline);
        }
        if (!enabled) rectangle(graphics, x, y, width, height, BACKGROUND.vhT(0.78f));
    }

    private void paintRepeats(NEs graphics, double x, double y, double width, double height, int repeats) {
        int segments = Math.min(repeats, (int) (width / Math.max(1, cLM(4))));
        for (int i = 1; i < segments; i++) {
            rectangle(graphics, x + i * width / segments, y + height * 0.16, cLM(1), height * 0.68, BACKGROUND.vhT(0.9f));
        }
    }

    private static void rectangle(NEs graphics, double x, double y, double width, double height, VJL color) {
        if (width > 0 && height > 0) {
            graphics.vhT(x, y, width, height, color);
        }
    }

    @Override
    public dse vhT(epf button, double x, double y, epe modifiers, int clicks) {
        if (!view.active.getBoolValue() || target == null) {
            return null;
        }
        if (rowLabels == null && x < labels()) {
            dse laneControl = laneControl(button, x, y, y, labels());
            if (laneControl != null) return laneControl;
        }
        if (button == epf.HEY || button == epf.vhT && modifiers.vhT()) {
            int index = cellAt(x, y);
            return index < 0 ? null : new CellGesture(target, index, x, y, null, true);
        }
        if (button != epf.vhT) {
            return null;
        }
        if (y >= cLM(4) && y < cLM(22)) {
            double width = gridControlWidth();
            if (x < width) {
                return target.loops() != null ? null : control(() ->
                        changeLayout(new StepGrid.Layout(layout.columns() == 16 ? 32 : 16, layout.division())));
            }
            if (x < 2 * width) {
                return target.loops() != null ? null : control(this::cycleDivision);
            }
            if (x < 3 * width) {
                return target.loops() != null ? null : control(() -> setFollow(!follow));
            }
            if (x < 5 * width) {
                return clipControl(current -> LaneLoopClip.edit(current, current.laneSettings().cycleLengthMode(),
                        Set.of(), "Set Lane Loop Length Mode", () -> {}));
            }
            double right = lWC() - pageControlsWidth();
            double arrow = Math.min(cLM(26), pageControlsWidth() / 4);
            if (x >= right && x < right + arrow) {
                return control(() -> changePage(-1));
            }
            if (x >= lWC() - arrow) {
                return control(() -> changePage(1));
            }
        }
        if (rowLabels == null && y >= bottom() && x <= cLM(59)) {
            return rowButton(x);
        }
        if (y >= bottom() && x >= tabStart() && x < tabStart() + PARAMETERS.length * tabWidth()) {
            Parameter selected = PARAMETERS[(int) ((x - tabStart()) / tabWidth())];
            return control(() -> {
                parameter = selected;
                msa();
            });
        }
        int index = cellAt(x, y);
        if (index < 0) {
            return null;
        }
        int column = index % grid().columns();
        double start = target.range().beat(page, column);
        double end = target.range().cellEnd(start);
        if (end <= start) {
            return null;
        }
        int key = target.rows().get(index / grid().columns()).key();
        StepGrid.Cell<StepNote> cell = StepGrid.cell(notes, key, target.channel(), start, end);
        return cell.note() != null || cell.canAdd() ? new CellGesture(target, index, x, y, cell.note(), false) : null;
    }

    private dse control(Runnable action) {
        return new dse() {
            @Override public void vhT(dJW release) {
                try {
                    action.run();
                } catch (Refused | IllegalArgumentException refused) {
                    Notifications.toast(refused.getMessage());
                } catch (RuntimeException | LinkageError failure) {
                    StepSequencer.MOD.log("Could not update the step sequencer", failure);
                } finally {
                    QJx();
                }
            }
        };
    }

    private dse clipControl(java.util.function.Consumer<EditorClip> action) {
        EditorClip source = target;
        return control(() -> {
            EditorClip current = EditorClip.read(editor, layout);
            if (view.active.getBoolValue() && source.equals(current)) {
                action.accept(current);
                refresh();
            }
        });
    }

    private double laneControlsStart(double width) { return Math.max(0, width - cLM(49)); }

    private dse laneControl(epf button, double x, double gridY, double pointerY, double width) {
        if (button != epf.vhT || gridY < top() || gridY >= bottom() || x < laneControlsStart(width)) return null;
        int row = firstRow + (int) ((gridY - top()) / rowHeight());
        if (row >= target.rows().size()) return null;
        LaneLoops.Key key = laneKey(target.rows().get(row).key());
        if (x < width - cLM(20)) return new LaneLengthGesture(target, key, x, pointerY);
        return clipControl(current -> {
            LaneLoops settings = current.laneSettings();
            LaneLoops.Lane lane = settings.lane(key);
            LaneLoopClip.edit(current, settings.withLane(key, new LaneLoops.Lane(lane.steps(), !lane.reverse())),
                    Set.of(key), "Set Lane Direction", () -> {});
        });
    }

    private final class LaneLengthGesture extends dse {
        private final EditorClip source;
        private final LaneLoops.Key key;
        private final double pressX;
        private final double pressY;
        private final LaneLoops.Lane original;
        private int steps;

        LaneLengthGesture(EditorClip source, LaneLoops.Key key, double pressX, double pressY) {
            this.source = source;
            this.key = key;
            this.pressX = pressX;
            this.pressY = pressY;
            original = lane(key.pitch());
            steps = original.steps();
        }

        @Override public boolean jC_() { return true; }
        @Override public void vhT(dJU press) { laneGesture = this; }
        @Override public void vhT(dKa move) { preview(move.BS(), move.uOI()); }

        private void preview(double x, double y) {
            if (laneGesture != this) return;
            double dx = x - pressX;
            double dy = pressY - y;
            double delta = Math.abs(dx) >= Math.abs(dy) ? dx : dy;
            steps = Math.clamp(original.steps() + (int) Math.round(delta / Math.max(1, cLM(5))),
                    1, source.baseSteps());
            msa();
            repaintRowLabels();
        }

        @Override public void vhT(dJW release) {
            if (laneGesture != this) return;
            preview(release.BS(), release.uOI());
            cancel();
            try {
                EditorClip current = EditorClip.read(editor, layout);
                if (steps != original.steps() && view.active.getBoolValue() && source.equals(current)) {
                    LaneLoops settings = current.laneSettings();
                    LaneLoopClip.edit(current, settings.withLane(key, new LaneLoops.Lane(steps, original.reverse())),
                            Set.of(key), "Set Lane Step Count", () -> {});
                    refresh();
                }
            } catch (Refused | IllegalArgumentException refused) {
                Notifications.toast(refused.getMessage());
            } catch (RuntimeException | LinkageError failure) {
                StepSequencer.MOD.log("Could not change the lane length", failure);
            } finally {
                QJx();
            }
        }

        private void cancel() {
            if (laneGesture == this) {
                laneGesture = null;
                msa();
                repaintRowLabels();
            }
        }

        @Override public void JQk() {
            cancel();
            super.JQk();
        }
    }

    private void changePage(int delta) {
        if (target != null) {
            int next = Math.clamp(page + delta, 0, target.range().pages() - 1);
            if (next != page) {
                setFollow(false);
                showPage(next);
            }
        }
    }

    private void showPage(int next) {
        page = next;
        playingColumn = -1;
        refresh();
        msa();
    }

    private void setFollow(boolean enabled) {
        follow = enabled;
        SETTINGS.putBoolean("follow", enabled);
        msa();
    }

    private void cycleDivision() {
        int next = switch (layout.division()) {
            case 16 -> 8;
            case 8 -> 32;
            default -> 16;
        };
        changeLayout(new StepGrid.Layout(layout.columns(), next));
    }

    private void changeLayout(StepGrid.Layout next) {
        int nextPage = (int) (page * layout.pageLength() / next.pageLength());
        gesture = null;
        layout = next;
        SETTINGS.putInt("columns", layout.columns());
        SETTINGS.putInt("division", layout.division());
        showPage(nextPage);
        repaintRowLabels();
    }

    private dse rowButton(double x) {
        int direction = x < cLM(32) ? -1 : 1;
        return control(() -> scrollRows(direction * Math.max(1, visibleRows() - 1)));
    }

    private void scrollRows(int delta) {
        if (target != null) {
            firstRow = Math.max(0, Math.min(maxFirstRow(target), firstRow + delta));
            msa();
            repaintRowLabels();
        }
    }

    private void repaintRowLabels() {
        if (rowLabels != null) {
            rowLabels.msa();
        }
    }

    private static long windowY(dvm widget) {
        long y = 0;
        for (dvm current = widget; current != null; current = current.acx()) {
            y += current.USF();
        }
        return y;
    }

    private final class RowLabels extends dvm {
        @Override public IqL mL_() { return IqL.vhT(); }
        @Override public IqL nj_() { return IqL.E3I(); }
        @Override public dvm Xzi() { return this; }

        private double gridOffset() {
            return windowY(StepWidget.this) - windowY(this);
        }

        @Override
        public void vhT(NEs graphics) {
            if (!view.active.getBoolValue() || target == null) {
                return;
            }
            graphics.aAX();
            try {
                graphics.vhT(kI_().vhT(ZyT(), this));
                VJL text = Pby().vhT(this);
                double offset = gridOffset();
                int rows = displayedRows();
                for (int row = 0; row < rows; row++) {
                    double y = rowTop(row);
                    paintRowLabel(graphics, target.rows().get(firstRow + row), lWC(), y + offset, rowBodyHeight(y), text);
                }
                double footer = bottom() + offset;
                rectangle(graphics, 0, footer, lWC(), cLM(25), STRIP);
                paintRowButtons(graphics, text, footer);
            } finally {
                graphics.UlY();
            }
        }

        @Override
        public dse vhT(epf button, double x, double y, epe modifiers, int clicks) {
            if (target == null) return null;
            double gridY = y - gridOffset();
            if (button == epf.vhT && gridY >= bottom() && x <= cLM(59)) return rowButton(x);
            return laneControl(button, x, gridY, y, lWC());
        }
    }

    private final class CellGesture extends dse {
        private final EditorClip source;
        private final int sourcePage = page;
        private final int origin;
        private final double pressX;
        private final double pressY;
        private final StepGrid.Event<StepNote> note;
        private final Parameter parameter = StepWidget.this.parameter;
        private final BitSet pending = new BitSet();
        private final Map<Integer, StepGrid.Event<StepNote>> erased = new HashMap<>();
        private final boolean erase;
        private int previous;
        private int value;
        private boolean dragged;
        private boolean moved;

        CellGesture(EditorClip source, int index, double pressX, double pressY, StepGrid.Event<StepNote> note, boolean erase) {
            this.source = source;
            origin = index;
            previous = index;
            this.pressX = pressX;
            this.pressY = pressY;
            this.note = note;
            this.erase = erase;
            value = note == null ? 0 : parameter.read(note);
        }

        @Override public boolean jC_() { return true; }

        @Override
        public void vhT(dJU press) {
            gesture = this;
            if (note == null) {
                addToStroke(origin);
                msa();
            }
        }

        @Override
        public void vhT(dKa move) {
            if (gesture == this) {
                dragTo(move.BS(), move.uOI());
                msa();
            }
        }

        private void dragTo(double x, double y) {
            if (note == null) {
                int index = cellAt(x, y);
                if (index < 0) {
                    previous = -1;
                } else {
                    if (previous < 0) {
                        addToStroke(index);
                    } else {
                        StepGrid.trace(source.range().layout().columns(), previous, index, this::addToStroke);
                    }
                    previous = index;
                }
                return;
            }
            double dy = pressY - y;
            dragged |= Math.abs(dy) >= cLM(4);
            moved |= dragged || Math.abs(pressX - x) >= cLM(4);
            if (dragged) {
                value = Math.clamp(parameter.read(note) + (int) Math.round(dy / Math.max(1, cLM(parameter.pixelsPerUnit))),
                        parameter.min, parameter.max);
            }
        }

        private void addToStroke(int index) {
            StepGrid.Range range = source.range();
            int columns = range.layout().columns();
            double start = range.beat(sourcePage, index % columns);
            double end = range.cellEnd(start);
            int key = source.rows().get(index / columns).key();
            if (end <= start || source.loops() != null && sourcePage * columns + index % columns >= lane(key).steps()) {
                return;
            }
            StepGrid.Cell<StepNote> cell = StepGrid.cell(notes, key, source.channel(), start, end);
            if (erase && cell.note() != null) {
                erased.putIfAbsent(index, cell.note());
                pending.set(index);
            } else if (!erase && cell.canAdd()) {
                pending.set(index);
            }
        }

        @Override
        public void vhT(dJW release) {
            try {
                if (gesture == this && view.active.getBoolValue()) {
                    dragTo(release.BS(), release.uOI());
                    commit();
                    refresh();
                }
            } catch (Refused | IllegalArgumentException refused) {
                Notifications.toast(refused.getMessage());
            } catch (RuntimeException | LinkageError failure) {
                StepSequencer.MOD.log("Could not edit the step", failure);
            } finally {
                QJx();
            }
        }

        private void commit() {
            EditorClip current = EditorClip.read(editor, layout);
            if (!matches(current)) {
                return;
            }
            if (note == null) {
                commitStroke(current);
                return;
            }
            StepGrid.Range range = current.range();
            int columns = range.layout().columns();
            double start = range.beat(sourcePage, origin % columns);
            double end = range.cellEnd(start);
            int key = current.rows().get(origin / columns).key();
            StepGrid.Cell<StepNote> cell = StepGrid.cell(current.notes(start, end), key, current.channel(), start, end);
            if (note.equals(cell.note())) {
                if (dragged && value != parameter.read(note)) {
                    if (parameter.changesPlacement()) {
                        commitPlacement(current, cell.note(), start);
                    } else if (current.loops() != null) {
                        StepNote step = cell.note().note();
                        LaneLoopClip.edit(current, current.loops(), Set.of(laneKey(key)), "Set Step " + parameter.label,
                                () -> {
                                    switch (parameter) {
                                        case VELOCITY -> LaneLoopClip.velocity(step.note(), value / 127.0);
                                        case REPEAT -> step.writeRepeat(value);
                                        case CHANCE -> step.writeChance(value);
                                        default -> throw new IllegalStateException();
                                    }
                                });
                    } else {
                        parameter.apply(cell.note().note(), value);
                    }
                } else if (!moved) {
                    if (current.loops() == null) {
                        PianoRoll.edit("Remove Step").remove(cell.note().note().note()).apply();
                    } else {
                        var note = cell.note().note().note();
                        LaneLoopClip.edit(current, current.loops(), Set.of(laneKey(key)), "Remove Step",
                                () -> LaneLoopClip.remove(note));
                    }
                }
            }
        }

        private String display() {
            if (parameter.changesPlacement()) {
                StepGrid.Range range = source.range();
                double start = range.beat(sourcePage, origin % range.layout().columns());
                return parameter.displayPlacement(parameter.placement(note, start, range, value), start, range.layout().step());
            }
            return parameter.display(value);
        }

        private void commitPlacement(EditorClip current, StepGrid.Event<StepNote> event, double cellStart) {
            StepGrid.Placement placement = parameter.placement(event, cellStart, current.range(), value);
            if (placement.equals(new StepGrid.Placement(event.key(), event.start(), event.end()))) {
                return;
            }
            if (!StepGrid.canPlace(event, placement, current.notes(placement.start(), placement.end()))) {
                throw new Refused("This edit would overlap another note on the same pitch and MIDI channel.");
            }
            var note = event.note().note();
            if (current.loops() != null) {
                var previous = laneKey(event.key());
                var next = laneKey(placement.key());
                if (placement.start() >= current.loops().lane(next).steps() * current.range().layout().step()) {
                    throw new Refused("That step is outside the destination lane's cycle.");
                }
                var changed = previous.equals(next) ? Set.of(previous) : Set.of(previous, next);
                LaneLoopClip.edit(current, current.loops(), changed, "Set Step " + parameter.label,
                        () -> LaneLoopClip.placement(current.clip(), current.loops(), note, placement));
                return;
            }
            Edit edit = PianoRoll.edit("Set Step " + parameter.label);
            switch (parameter) {
                case OFFSET -> edit.move(note, placement.start());
                case LENGTH -> edit.setEnd(note, placement.end());
                case PITCH -> edit.setKey(note, placement.key());
                default -> throw new IllegalStateException();
            }
            edit.apply();
        }

        private boolean matches(EditorClip current) {
            return current != null && current.clip().equals(source.clip()) && current.range().equals(source.range())
                    && current.channel() == source.channel() && current.rows().equals(source.rows())
                    && Objects.equals(current.loops(), source.loops()) && page == sourcePage;
        }

        private void commitStroke(EditorClip current) {
            StepGrid.Range range = current.range();
            int columns = range.layout().columns();
            List<StepGrid.Event<StepNote>> existing = current.notes(range.beat(sourcePage, 0), range.pageEnd(sourcePage));
            String label = erase ? "Erase Steps" : pending.cardinality() == 1 ? "Add Step" : "Draw Steps";
            Edit edit = current.loops() == null ? PianoRoll.edit(label) : null;
            var changed = new HashSet<LaneLoops.Key>();
            var mutations = new ArrayList<Runnable>();
            for (int index = pending.nextSetBit(0); index >= 0; index = pending.nextSetBit(index + 1)) {
                double start = range.beat(sourcePage, index % columns);
                double end = range.cellEnd(start);
                int key = current.rows().get(index / columns).key();
                StepGrid.Cell<StepNote> cell = StepGrid.cell(existing, key, current.channel(), start, end);
                if (erase && erased.get(index).equals(cell.note())) {
                    var note = cell.note().note().note();
                    if (edit != null) {
                        edit.remove(note);
                    } else {
                        changed.add(laneKey(key));
                        mutations.add(() -> LaneLoopClip.remove(note));
                    }
                } else if (!erase && cell.canAdd()) {
                    if (edit != null) {
                        edit.add(current.clip(), current.channel(), key, start, range.noteLength(start), source.velocity(), null);
                    } else {
                        var lane = laneKey(key);
                        changed.add(lane);
                        mutations.add(() -> LaneLoopClip.add(current.clip(), current.loops(), lane, start, range.noteLength(start), source.velocity()));
                    }
                }
            }
            if (edit != null) {
                edit.apply();
            } else if (!mutations.isEmpty()) {
                LaneLoopClip.edit(current, current.loops(), changed, label, () -> mutations.forEach(Runnable::run));
            }
        }

        @Override
        public void JQk() {
            if (gesture == this) {
                gesture = null;
                msa();
            }
            super.JQk();
        }
    }
}
