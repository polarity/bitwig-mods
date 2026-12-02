package com.bitwig.mods.stepsequencer;

import java.util.ArrayList;
import java.util.List;

final class StepGridTest {
    public static void main(String[] args) {
        for (int columns : new int[] {16, 32}) {
            for (int division : new int[] {8, 16, 32}) {
                checkLayout(columns, division);
            }
        }
        equal(new StepGrid.Layout(16, 16), new StepGrid.Layout(24, 0), "invalid settings");
        System.out.println("STEP_GRID_OK all six layouts");
    }

    private static void checkLayout(int columns, int division) {
        double step = 4.0 / division;
        double start = 2.5;
        double secondPage = start + columns * step;
        double end = secondPage + step / 2;
        StepGrid.Layout layout = new StepGrid.Layout(columns, division);
        StepGrid.Range range = new StepGrid.Range(start, end, layout);
        equal(2, range.pages(), "partial last page");
        equal(1, new StepGrid.Range(start, secondPage, layout).pages(), "exact page boundary");
        equal(secondPage, range.beat(1, 0), "clip-relative page start");
        equal(end, range.pageEnd(1), "partial page end");
        equal(0, range.playbackPage(start), "loop return");
        equal(0, range.playbackPage(secondPage - step / 8), "before page boundary");
        equal(1, range.playbackPage(secondPage), "at page boundary");
        equal(-1, range.playbackPage(end), "clip end excluded");
        equal(-1, range.playbackPage(Double.NaN), "stopped transport");
        equal(columns - 1, range.playbackColumn(0, secondPage - step / 8), "last column");
        equal(-1, range.playbackColumn(0, secondPage), "off-page playhead");
        equal(0, range.playbackColumn(1, end - step / 8), "partial last column");
        equal(Math.min(0.25, step), range.noteLength(start), "default note length");
        equal(Math.min(0.25, step / 2), range.noteLength(secondPage), "trimmed drawn note");

        var note = new StepGrid.Event<>("note", 60, 0, start, start + step / 4, 0.8);
        var offset = StepGrid.offset(note, start, range, 1);
        equal(start + step / 4, offset.start(), "offset step");
        equal(step / 4, offset.end() - offset.start(), "offset preserves duration");
        equal(start + step / 2, StepGrid.length(note, range, 1).end(), "length step");
        var held = new StepGrid.Event<>("held", 60, 0, secondPage - step, end, 0.8);
        var continuation = StepGrid.cell(List.of(held), 60, 0, secondPage, end);
        equal(true, continuation.continuation(), "held note across pages");
        equal(false, continuation.canAdd(), "held note protected");
        var stacked = new StepGrid.Event<>("stacked", 60, 1, start, start + step / 4, 0.8);
        var ambiguous = StepGrid.cell(List.of(note, stacked), 60, 0, start, start + step);
        equal(2, ambiguous.starts(), "multiple note starts");
        equal(null, ambiguous.note(), "ambiguous cell protected");

        var visited = new ArrayList<Integer>();
        StepGrid.trace(columns, columns - 3, 2 * columns - 1, visited::add);
        equal(List.of(2 * columns - 2, 2 * columns - 1), visited, "diagonal drag near right edge");
    }

    private static void equal(Object expected, Object actual, String label) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
        }
    }
}
