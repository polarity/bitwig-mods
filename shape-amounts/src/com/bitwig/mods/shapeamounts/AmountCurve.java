package com.bitwig.mods.shapeamounts;

import java.util.ArrayList;
import java.util.List;

/** Open curve over the ordered targets. Amounts are signed fractions of Inspector travel. */
record AmountCurve(List<Point> points) {
    // The bow is the signed offset from the chord at the next segment's midpoint.
    record Point(double x, double amount, double bow) {}

    AmountCurve {
        points = List.copyOf(points);
    }

    static AmountCurve fromAmounts(double[] amounts) {
        var points = new ArrayList<Point>(amounts.length);
        for (int i = 0; i < amounts.length; i++) {
            if (i > 0 && i < amounts.length - 1 && amounts[i - 1] == amounts[i] && amounts[i] == amounts[i + 1]) {
                continue; // One segment covers a flat run while keeping every target sample visible.
            }
            points.add(new Point(position(i, amounts.length), amounts[i], 0));
        }
        return new AmountCurve(points);
    }

    AmountCurve straighten() {
        if (points.size() <= 1) return this;
        return new AmountCurve(List.of(new Point(0, at(0), 0), new Point(1, at(1), 0)));
    }

    static double position(int index, int count) {
        return count == 1 ? 0 : (double) index / (count - 1);
    }

    int segment(double x) {
        int low = 0, high = points.size() - 1;
        while (high - low > 1) {
            int middle = (low + high) >>> 1;
            if (x < points.get(middle).x()) high = middle;
            else low = middle;
        }
        return low;
    }

    double at(double x) {
        if (points.size() == 1) return points.getFirst().amount();
        int index = segment(x);
        Point left = points.get(index), right = points.get(index + 1);
        if (x <= left.x()) return left.amount();
        if (x >= right.x()) return right.amount();
        double t = (x - left.x()) / (right.x() - left.x());
        double chord = Math.fma(t, right.amount() - left.amount(), left.amount());
        double floor = Math.min(-1, Math.min(left.amount(), right.amount()));
        double ceiling = Math.max(1, Math.max(left.amount(), right.amount()));
        return Math.clamp(Math.fma(4 * t * (1 - t), left.bow(), chord), floor, ceiling);
    }

    double midpoint(int segment) {
        return (points.get(segment).x() + points.get(segment + 1).x()) / 2;
    }

    boolean interior(int index) { return index > 0 && index < points.size() - 1; }

    AmountCurve move(int index, double x, double amount, double spacing) {
        Point point = points.get(index);
        if (interior(index)) {
            double left = points.get(index - 1).x();
            double right = points.get(index + 1).x();
            // A narrow view may already contain points closer than the pointer's hit radius.
            double min = Math.min(left + spacing, point.x());
            double max = Math.max(right - spacing, point.x());
            x = Math.clamp(x, min, max);
        } else {
            x = point.x();
        }
        if (x == point.x() && amount == point.amount()) return this;
        var next = new ArrayList<>(points);
        next.set(index, new Point(x, amount, point.bow()));
        return new AmountCurve(next);
    }

    AmountCurve insert(double x, double amount, double spacing) {
        if (points.size() < 2 || x <= 0 || x >= 1) return this;
        int index = segment(x);
        Point left = points.get(index), right = points.get(index + 1);
        if (x - left.x() < spacing || right.x() - x < spacing) return this;
        double t = (x - left.x()) / (right.x() - left.x());
        var next = new ArrayList<>(points);
        // Splitting a quadratic on the curve preserves the bend on both sides.
        next.set(index, new Point(left.x(), left.amount(), left.bow() * t * t));
        next.add(index + 1, new Point(x, amount, left.bow() * (1 - t) * (1 - t)));
        return new AmountCurve(next);
    }

    AmountCurve remove(int index) {
        if (!interior(index)) return this;
        var next = new ArrayList<>(points);
        Point left = next.get(index - 1);
        next.set(index - 1, new Point(left.x(), left.amount(), 0));
        next.remove(index);
        return new AmountCurve(next);
    }

    AmountCurve bend(int segment, double midpointAmount) {
        Point left = points.get(segment), right = points.get(segment + 1);
        var next = new ArrayList<>(points);
        next.set(segment, new Point(left.x(), left.amount(), midpointAmount - (left.amount() + right.amount()) / 2));
        return new AmountCurve(next);
    }
}
