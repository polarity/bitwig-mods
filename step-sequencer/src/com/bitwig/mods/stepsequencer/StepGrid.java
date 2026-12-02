package com.bitwig.mods.stepsequencer;

import java.util.List;
import java.util.function.IntConsumer;

final class StepGrid {
    static final double DEFAULT_NOTE_LENGTH = 0.25;
    private static final double NATIVE_TICK = 1.0 / 1048576;
    private static final double EPSILON = 1e-9;

    record Layout(int columns, int division) {
        Layout {
            columns = columns == 32 ? 32 : 16;
            division = switch (division) {
                case 8, 32 -> division;
                default -> 16;
            };
        }

        double step() { return 4.0 / division; }
        double pageLength() { return columns * step(); }
        double increment() { return step() / 4; }
        int beatInterval() { return division / 4; }
    }

    record Range(double start, double end, Layout layout) {
        int pages() {
            return Math.max(1, (int) Math.ceil((end - start - EPSILON) / layout.pageLength()));
        }

        double beat(int page, int column) {
            return start + page * layout.pageLength() + column * layout.step();
        }

        double pageEnd(int page) {
            return Math.min(end, beat(page + 1, 0));
        }

        double cellEnd(double cellStart) {
            return Math.min(end, cellStart + layout.step());
        }

        double noteLength(double cellStart) {
            return Math.min(DEFAULT_NOTE_LENGTH, cellEnd(cellStart) - cellStart);
        }

        int playbackPage(double beat) {
            return Double.isFinite(beat) && beat >= start && beat < end
                    ? Math.min(pages() - 1, (int) ((beat - start) / layout.pageLength())) : -1;
        }

        int playbackColumn(int page, double beat) {
            double first = beat(page, 0);
            if (!Double.isFinite(beat) || beat < first || beat >= pageEnd(page)) {
                return -1;
            }
            return (int) ((beat - first) / layout.step());
        }
    }

    record Event<T>(T note, int key, int channel, double start, double end, double velocity) {}

    record Placement(int key, double start, double end) {
        boolean overlaps(Event<?> other) {
            return key == other.key() && start < other.end() - EPSILON && other.start() < end - EPSILON;
        }
    }

    static Placement offset(Event<?> note, double cellStart, Range range, int increments) {
        double length = note.end() - note.start();
        double latest = Math.min(range.cellEnd(cellStart) - NATIVE_TICK, range.end() - length);
        // Existing notes can extend beyond the editable range. Leave those tails intact.
        latest = Math.max(note.start(), latest);
        double start = Math.clamp(note.start() + increments * range.layout().increment(), cellStart, latest);
        return new Placement(note.key(), start, start + length);
    }

    static Placement length(Event<?> note, Range range, int increments) {
        double increment = range.layout().increment();
        double minimum = Math.min(note.end(), note.start() + increment);
        double end = Math.clamp(note.end() + increments * increment, minimum, Math.max(note.end(), range.end()));
        return new Placement(note.key(), note.start(), end);
    }

    static boolean canPlace(Event<?> source, Placement placement, List<? extends Event<?>> events) {
        Placement original = new Placement(source.key(), source.start(), source.end());
        for (Event<?> other : events) {
            if (other.note().equals(source.note()) || other.channel() != source.channel() || !placement.overlaps(other)) {
                continue;
            }
            // Shortening an existing overlap is safe. Moving into an overlap can cut another note in Bitwig.
            if (placement.key() != original.key() || placement.start() != original.start() || placement.end() > original.end()) {
                return false;
            }
        }
        return true;
    }

    record Cell<T>(Event<T> note, int starts, boolean continuation, boolean cuts) {
        boolean canAdd() {
            return starts == 0 && !continuation && !cuts;
        }
    }

    static <T> Cell<T> cell(List<Event<T>> events, int key, int channel, double start, double end) {
        Event<T> note = null;
        int starts = 0;
        boolean continuation = false;
        boolean cuts = false;
        for (Event<T> event : events) {
            if (event.key() != key) {
                continue;
            }
            if (event.start() >= start - EPSILON && event.start() < end - EPSILON) {
                starts++;
                note = event;
            } else if (event.start() < start - EPSILON && event.end() > start + EPSILON) {
                continuation = true;
            }
            if (event.channel() == channel && event.start() < end - EPSILON && event.end() > start + EPSILON) {
                cuts = true;
            }
        }
        return new Cell<>(starts == 1 ? note : null, starts, continuation, cuts);
    }

    static int velocity127(double velocity) {
        return Math.max(1, Math.min(127, (int) Math.round(velocity * 127)));
    }

    /** Visit intermediate cells when the pointer travels farther than one cell between mouse events. */
    static void trace(int columns, int from, int to, IntConsumer visit) {
        int column = from % columns;
        int row = from / columns;
        int dx = to % columns - column;
        int dy = to / columns - row;
        int distance = Math.max(Math.abs(dx), Math.abs(dy));
        for (int i = 1; i <= distance; i++) {
            int x = column + (int) Math.round((double) dx * i / distance);
            int y = row + (int) Math.round((double) dy * i / distance);
            visit.accept(y * columns + x);
        }
    }
}
