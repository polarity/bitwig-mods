package com.bitwig.mods.stepsequencer;

import java.util.List;
import java.util.Map;
import java.util.Set;

final class LaneLoopsTest {
    public static void main(String[] args) {
        var kick = new LaneLoops.Key(0, 36);
        var snare = new LaneLoops.Key(0, 38);
        var hat = new LaneLoops.Key(0, 42);
        var rim = new LaneLoops.Key(1, 42);
        var layout = new StepGrid.Layout(16, 16);
        var loops = new LaneLoops(layout, 0, Map.of(
                hat, new LaneLoops.Lane(15, true), rim, new LaneLoops.Lane(10, false),
                snare, new LaneLoops.Lane(12, false)));
        equal(240, loops.clipSteps(Set.of(kick, hat, rim, snare)));
        equal(64, loops.cycleLengthMode().clipSteps(Set.of(kick, hat, rim, snare)));
        equal(128, loops.cycleLengthMode().cycleLengthMode().clipSteps(Set.of(kick, hat, rim, snare)));
        equal(loops, loops.cycleLengthMode().cycleLengthMode().cycleLengthMode());
        for (int columns : new int[] {16, 32}) {
            for (int division : new int[] {8, 16, 32}) {
                for (int fixedBeats : new int[] {0, 16, 32}) {
                    var state = new LaneLoops(new StepGrid.Layout(columns, division), fixedBeats, loops.lanes());
                    equal(state, LaneLoops.fromHeader(state.headerPitch(), state.lanes()));
                }
            }
        }
        equal(14, loops.lane(hat).patternStep(0));
        equal(0, loops.lane(hat).patternStep(14));
        equal(14, loops.lane(hat).patternStep(15));
        equal(0, loops.lane(rim).patternStep(10));

        var pattern = List.of(
                new StepGrid.Event<>("first", 42, 0, 0.0625, 0.5625, 0.75),
                new StepGrid.Event<>("last", 42, 0, 3.5, 3.75, 0.5),
                new StepGrid.Event<>("parked", 42, 0, 3.75, 4, 0.5));
        equal(List.of(new LaneLoops.Hit<>("last", 0, 0.25),
                        new LaneLoops.Hit<>("first", 3.5625, 3.75),
                        new LaneLoops.Hit<>("last", 3.75, 4)),
                loops.render(hat, pattern, 16));
        var reopened = loops.withLane(hat, new LaneLoops.Lane(16, false));
        equal(3, reopened.render(hat, pattern, 16).size());

        var excessive = new LaneLoops(layout, 0, Map.of(
                hat, new LaneLoops.Lane(15, false), rim, new LaneLoops.Lane(13, false),
                snare, new LaneLoops.Lane(11, false)));
        try {
            excessive.clipSteps(Set.of(kick, hat, rim, snare));
            throw new AssertionError("an unbounded cycle was accepted");
        } catch (IllegalArgumentException expected) {
            equal(64, excessive.cycleLengthMode().clipSteps(Set.of(kick, hat, rim, snare)));
        }

        var multipage = new LaneLoops(layout, 0, Map.of(), 48);
        equal(12.0, multipage.patternBeats());
        equal(48, multipage.lane(kick).steps());
        equal(3, new StepGrid.Range(0, multipage.patternBeats(), layout).pages());
        var shorter = multipage.withLane(hat, new LaneLoops.Lane(24, true));
        equal(48, shorter.clipSteps(Set.of(kick, hat)));
        equal(List.of(new LaneLoops.Hit<>("second page", 0.25, 0.5),
                        new LaneLoops.Hit<>("second page", 6.25, 6.5)),
                shorter.render(hat, List.of(new StepGrid.Event<>("second page", 42, 0, 5.5, 5.75, 0.5)), 48));
        var fallback = multipage.withLane(hat, new LaneLoops.Lane(47, false));
        equal(48, fallback.clipSteps(Set.of(kick, hat)));
        equal(24, shorter.clipSteps(Set.of(hat)));
        equal(48, shorter.usePatternLength().clipSteps(Set.of(hat)));
        equal(shorter.usePatternLength(), shorter.cycleLengthMode().cycleLengthMode().cycleLengthMode());
        equal(shorter, LaneLoops.fromHeader(shorter.headerPitch(), shorter.lanes(), shorter.patternSteps()));
        System.out.println("LANE_LOOPS_OK periods, phase, reverse, guards, tails and metadata");
    }

    private static void equal(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
