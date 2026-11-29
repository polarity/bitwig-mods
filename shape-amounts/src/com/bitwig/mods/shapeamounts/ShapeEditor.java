package com.bitwig.mods.shapeamounts;

import java.util.Locale;

import bitwig.obf.NVD; // native property listener
import bitwig.obf.SZB; // color
import bitwig.obf.dBz; // button
import bitwig.obf.dLg; // mouse release
import bitwig.obf.dLk; // mouse drag
import bitwig.obf.dXL; // widget group
import bitwig.obf.doV; // widget container
import bitwig.obf.dtt; // native mouse gesture
import bitwig.obf.dwF; // widget
import bitwig.obf.eqv; // keyboard modifiers
import bitwig.obf.eqw; // mouse button
import bitwig.obf.zfc; // fill width policy
import com.bitwig.base.geom.uXa; // size in device pixels
import com.bitwig.flt.document.core.master.dEy; // named Undo transaction
import com.bitwig.graphics.ijY;
import com.bitwig.ramona.core.ytz; // native document root

final class ShapeEditor {
    private final ytz document;
    private final MappingAmounts targets;
    private final Graph graph;
    private final NVD amountChanged = event -> externalEdit();
    private AmountCurve curve;
    private dEy undo;
    private boolean writing;
    private boolean watching;
    private boolean stale;
    private String status = "";
    private int selected = -1;
    private int externalRevision;
    private Double dragAmount;

    ShapeEditor(ytz document, MappingAmounts targets) {
        this.document = document;
        this.targets = targets;
        curve = AmountCurve.fromAmounts(targets.read());
        graph = new Graph();
    }

    dwF build() {
        var controls = dXL.unz(3);
        controls.IvP(graph);
        if (targets.size() > 1) {
            var straighten = dBz.beI("Straighten", () -> applyOnce(curve.straighten()));
            straighten.a_(zfc.beI());
            straighten.zzi("Make a straight line between the current start and end amounts");
            controls.IvP(straighten);
        }
        return doV.beI(controls, 3, 3, 3, 3);
    }

    private void applyOnce(AmountCurve next) {
        try {
            apply(next, false);
        } finally {
            finish();
        }
    }

    private boolean current() {
        if (stale) return false;
        if (targets.stillCurrent()) return true;
        stale = true;
        status = "Targets changed. Reopen Shape Amounts.";
        graph.OCx();
        return false;
    }

    private void externalEdit() {
        if (writing || !current() || targets.matches(curve)) return;
        finish();
        curve = AmountCurve.fromAmounts(targets.read());
        externalRevision++;
        status = "";
        graph.OCx();
    }

    private boolean begin(boolean dragging) {
        if (undo != null) return true;
        var change = new dEy();
        // A drag spans multiple GUI events. Bitwig requires its long-running Undo mode until release.
        if (!change.beI(document, "Shape Amounts", null, dragging)) return false;
        undo = change;
        return true;
    }

    private void finish() {
        dragAmount = null;
        var change = undo;
        undo = null;
        if (change == null) return;
        try {
            change.Gef();
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            ShapeAmounts.log("could not finish the Shape Amounts Undo step", failure);
        }
    }

    private boolean apply(AmountCurve next, boolean dragging) {
        try {
            if (!current()) return false;
            writing = true;
            if (!targets.apply(next, () -> begin(dragging))) {
                status = "Finish the current Bitwig edit and try again.";
                return false;
            }
            curve = targets.matches(next) ? next : AmountCurve.fromAmounts(targets.read());
            status = "";
            return true;
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            stale = true;
            status = "Amounts unavailable. Reopen Shape Amounts.";
            ShapeAmounts.log("could not edit the modulation amounts", failure);
            return false;
        } finally {
            writing = false;
            graph.OCx();
        }
    }

    private final class Graph extends doV {
        private static final int HEIGHT = 158;
        private static final SZB ACCENT = SZB.beI("#e3a172");

        Graph() {
            qye();
            zzi(targets.size() == 1 ? "Drag the point to set the amount"
                    : "Drag squares to move points and diamonds to bend segments. Double-click to add or remove a point.");
            I_();
        }

        @Override public dwF neH() { return this; }
        @Override public boolean iD_() { return true; }

        // The Inspector measures both axes. This container paints its own content and has no child to measure.
        @Override public uXa iI_() { return BBg(160, HEIGHT); } // natural size
        @Override public uXa mM_() { return BBg(0, HEIGHT); } // minimum size
        @Override public uXa nk_() { return new uXa(Long.MAX_VALUE, wGt(HEIGHT)); } // maximum size

        @Override public void iB_() {
            super.iB_();
            if (!watching) {
                watching = true;
                targets.watch(amountChanged);
            }
            externalEdit();
        }

        @Override public void iC_() {
            detach();
            super.iC_();
        }

        @Override public void iz_() {
            detach();
            super.iz_();
        }

        private void detach() {
            if (watching) {
                watching = false;
                targets.unwatch(amountChanged);
            }
            finish();
        }

        private Plot plot() {
            double extent = 1;
            for (var point : curve.points()) extent = Math.max(extent, Math.abs(point.amount()));
            return new Plot(wGt(39), wGt(11), rtK() - wGt(49), cBV() - wGt(34), extent);
        }

        @Override public void beI(ijY g) {
            Plot plot = plot();
            if (plot.width() <= 0 || plot.height() <= 0) return;
            var font = kJ_().beI(fxI(), this);
            var ink = mWG().beI(this);
            var faint = ink.beI(0.65f);
            g.ZRB();
            try {
                g.beI(font);
                g.Gef(plot.left(), plot.top(), plot.width(), plot.height());
                g.sCA(ink.beI(0.08f));
                g.scr();
                for (int tick = -4; tick <= 4; tick++) {
                    double value = tick * plot.extent() / 4;
                    double y = plot.y(value);
                    g.Gef(plot.left(), y, plot.width(), 1);
                    g.sCA(ink.beI(tick == 0 ? 0.32f : tick % 2 == 0 ? 0.14f : 0.08f));
                    g.scr();
                    if (tick % 4 == 0) {
                        String label = tick == 0 ? "0%" : String.format(Locale.ROOT, "%+.0f%%", value * 100);
                        g.beI(wGt(2), y + wGt(3), label, faint);
                    }
                }
                if (targets.size() > 1) drawCurve(g, plot);
                for (int i = 0; i < targets.size(); i++) {
                    double x = AmountCurve.position(i, targets.size());
                    g.gNZ();
                    g.Gef(plot.x(x), plot.y(curve.at(x)), wGt(i == selected ? 3 : 2));
                    g.sCA(i == selected ? ink : ACCENT);
                    g.scr();
                }
                drawHandles(g, plot, ink);
                String detail = detail();
                while (!detail.isEmpty() && font.beI(detail).BBg() > rtK() - wGt(8)) {
                    detail = detail.substring(0, detail.offsetByCodePoints(detail.length(), -1));
                }
                g.beI(wGt(3), cBV() - wGt(5), detail, faint);
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                stale = true;
                status = "Amounts unavailable. Reopen Shape Amounts.";
                ShapeAmounts.log("could not draw the amount editor", failure);
            } finally {
                g.jTs();
            }
        }

        private void drawCurve(ijY g, Plot plot) {
            g.sCA(ACCENT);
            g.gNZ();
            g.Gef(plot.x(0), plot.y(curve.at(0)));
            int steps = Math.max(1, (int) plot.width());
            for (int i = 1; i <= steps; i++) {
                double x = (double) i / steps;
                g.beI(plot.x(x), plot.y(curve.at(x)));
            }
            g.wLf();
        }

        private void drawHandles(ijY g, Plot plot, SZB ink) {
            g.sCA(ink.beI(0.78f));
            for (int i = 0; i + 1 < curve.points().size(); i++) {
                if (!showsBendHandle(curve, plot, i)) continue;
                double x = curve.midpoint(i);
                diamond(g, plot.x(x), plot.y(curve.at(x)), wGt(4));
            }
            g.sCA(ink);
            double radius = wGt(4);
            for (var point : curve.points()) {
                g.gNZ();
                g.Gef(plot.x(point.x()) - radius, plot.y(point.amount()) - radius, radius * 2, radius * 2);
                g.wLf();
            }
        }

        private void diamond(ijY g, double x, double y, double radius) {
            g.gNZ();
            g.Gef(x, y - radius);
            g.beI(x + radius, y);
            g.beI(x, y + radius);
            g.beI(x - radius, y);
            g.beI(x, y - radius);
            g.wLf();
        }

        private String detail() {
            if (!status.isEmpty()) return status;
            if (dragAmount != null) return String.format(Locale.ROOT, "%+.1f%%", dragAmount * 100);
            if (selected >= 0) return targets.label(selected);
            return targets.size() == 1 ? "Drag to set amount" : "Double-click to add/remove points";
        }

        @Override public dtt Gef(eqw button, double x, double y, eqv mods, int clickIndex) {
            if (button != eqw.beI) return null;
            try {
                externalEdit();
                if (!stale) return gestureAt(x, y, clickIndex);
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                ShapeAmounts.log("could not start the modulation amount gesture", failure);
            }
            return null;
        }

        private dtt gestureAt(double x, double y, int clickIndex) {
            var plot = plot();
            if (plot.width() <= 0 || plot.height() <= 0) return null;
            var original = curve;
            double fraction = (x - plot.left()) / plot.width();
            int point = nearestKnot(plot, original, x, y);
            double spacing = wGt(5) / plot.width();
            // Bitwig numbers the clicks in a sequence from zero.
            if (clickIndex == 1 && original.points().size() > 1) {
                if (point >= 0) return clickEdit(x, y, original.remove(point));
                if (!plot.contains(x, y)) return null;
                double onCurve = original.at(fraction);
                double amount = Math.abs(y - plot.y(onCurve)) <= wGt(4) ? onCurve : plot.amount(y);
                return clickEdit(x, y, original.insert(fraction, amount, spacing));
            }

            int segment = point < 0 ? bendSegment(plot, original, fraction, x, y) : -1;
            int sample = nearestSample(plot, original, x, y);
            if (point < 0 && segment < 0 && sample < 0) return null;
            selected = sample;
            int revision = externalRevision;
            OCx();
            return dragEdit(plot, original, x, y, spacing, point, segment, revision);
        }

        private dtt clickEdit(double x, double y, AmountCurve next) {
            int revision = externalRevision;
            return new dtt() {
                @Override public void beI(dLg release) {
                    try {
                        if (!stale && revision == externalRevision && next != curve
                                && Math.hypot(release.wLf() - x, release.dvk() - y) <= wGt(4)) {
                            selected = -1;
                            applyOnce(next);
                        }
                    } finally {
                        super.beI(release);
                    }
                }

                @Override public boolean jD_() { return true; }
            };
        }

        private dtt dragEdit(Plot plot, AmountCurve original, double x, double y, double spacing,
                             int point, int segment, int revision) {
            return new dtt() {
                private boolean stopped;
                private boolean moved;

                @Override public void beI(dLk move) {
                    if (stopped || stale || externalRevision != revision || (point < 0 && segment < 0)) return;
                    double dx = move.wLf() - x, dy = y - move.dvk();
                    if (!Double.isFinite(dx) || !Double.isFinite(dy) || (!moved && Math.hypot(dx, dy) < wGt(2))) return;
                    moved = true;
                    double delta = 2 * plot.extent() * dy / plot.height();
                    AmountCurve next;
                    if (point >= 0) {
                        var knot = original.points().get(point);
                        double amount = delta == 0 ? knot.amount() : Math.clamp(knot.amount() + delta, -1, 1);
                        next = original.move(point, knot.x() + dx / plot.width(), amount, spacing);
                        dragAmount = amount;
                    } else {
                        double mid = original.midpoint(segment);
                        double amount = Math.clamp(original.at(mid) + delta, -1, 1);
                        next = delta == 0 ? original : original.bend(segment, amount);
                        dragAmount = next.at(mid);
                    }
                    stopped = !apply(next, true);
                    if (stopped) finish();
                }

                @Override public void beI(dLg release) {
                    try {
                        endDrag();
                    } finally {
                        super.beI(release);
                    }
                }

                @Override public void jW_() { endDrag(); }
                @Override public boolean jD_() { return true; }
            };
        }

        private void endDrag() {
            finish();
            OCx();
        }

        private boolean showsBendHandle(AmountCurve original, Plot plot, int segment) {
            double span = original.points().get(segment + 1).x() - original.points().get(segment).x();
            return span * plot.width() >= wGt(20);
        }

        private int bendSegment(Plot plot, AmountCurve original, double fraction, double x, double y) {
            if (original.points().size() < 2 || fraction <= 0 || fraction >= 1) return -1;
            int segment = original.segment(fraction);
            double mid = original.midpoint(segment);
            if (showsBendHandle(original, plot, segment)
                    && Math.hypot(x - plot.x(mid), y - plot.y(original.at(mid))) <= wGt(6)) return segment;
            return Math.abs(y - plot.y(original.at(fraction))) <= wGt(6) ? segment : -1;
        }

        private int nearestKnot(Plot plot, AmountCurve original, double x, double y) {
            double nearestDistance = wGt(6);
            int nearestIndex = -1;
            for (int i = 0; i < original.points().size(); i++) {
                var point = original.points().get(i);
                double distance = Math.hypot(x - plot.x(point.x()), y - plot.y(point.amount()));
                if (distance <= nearestDistance) {
                    nearestDistance = distance;
                    nearestIndex = i;
                }
            }
            return nearestIndex;
        }

        private int nearestSample(Plot plot, AmountCurve original, double x, double y) {
            double nearestDistance = wGt(5);
            int nearestIndex = -1;
            for (int i = 0; i < targets.size(); i++) {
                double point = AmountCurve.position(i, targets.size());
                double distance = Math.hypot(x - plot.x(point), y - plot.y(original.at(point)));
                if (distance <= nearestDistance) {
                    nearestDistance = distance;
                    nearestIndex = i;
                }
            }
            return nearestIndex;
        }
    }

    private record Plot(double left, double top, double width, double height, double extent) {
        double x(double fraction) { return left + width * fraction; }
        double y(double amount) { return top + height * (1 - amount / extent) / 2; }
        double amount(double y) { return Math.clamp(extent * (1 - 2 * (y - top) / height), -1, 1); }
        boolean contains(double x, double y) { return x >= left && x <= left + width && y >= top && y <= top + height; }
    }
}
