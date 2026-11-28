package com.bitwig.mods.multibuseq;

import bitwig.obf.aQJ; // native graph sampler callback
import com.bitwig.graphics.SYo;
import java.util.Arrays;

/** Reusable polyline in viewport pixels. Straight runs stay within a quarter pixel of the native points. */
final class TracePath implements aQJ {
    private double[] xs = new double[128], ys = new double[128];
    private int size, runStart;
    private double minSlope, maxSlope;
    private Object viewport;
    private long width, height, sampledAt;

    boolean fits(Object view, long w, long h) { return view == viewport && w == width && h == height; }
    boolean begin(Object view, long w, long h, long now, long period) {
        if (fits(view, w, h) && now - sampledAt < period) return false;
        viewport = view; width = w; height = h; sampledAt = now;
        size = runStart = 0;
        return true;
    }
    @Override public void accept(double x, double y, int kind) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            if (size > runStart) add(Double.NaN, Double.NaN);
            runStart = size;
            return;
        }
        if (size == runStart) { add(x, y); return; }
        int anchor = size - 2;
        if (anchor >= runStart && x > xs[size - 1]) {
            double dx = x - xs[anchor];
            double slope = (y - ys[anchor]) / dx;
            if (xs[size - 1] > xs[anchor] && slope >= minSlope && slope <= maxSlope) {
                xs[size - 1] = x; ys[size - 1] = y;
                minSlope = Math.max(minSlope, slope - 0.25 / dx);
                maxSlope = Math.min(maxSlope, slope + 0.25 / dx);
                return;
            }
        }
        double dx = x - xs[size - 1], dy = y - ys[size - 1];
        minSlope = dx > 0 ? (dy - 0.25) / dx : Double.POSITIVE_INFINITY;
        maxSlope = dx > 0 ? (dy + 0.25) / dx : Double.NEGATIVE_INFINITY;
        add(x, y);
    }
    private void add(double x, double y) {
        if (size == xs.length) { xs = Arrays.copyOf(xs, size * 2); ys = Arrays.copyOf(ys, size * 2); }
        xs[size] = x; ys[size++] = y;
    }
    void paint(SYo graphics, long dx, long dy, boolean fill) {
        if (size == 0) return;
        double bottom = dy + height, last = Double.NaN;
        graphics.nVd();
        for (int i = 0; i < size; i++) {
            double x = xs[i] + dx, y = ys[i] + dy;
            if (Double.isNaN(x)) {
                if (fill && Double.isFinite(last)) graphics.cfM(last, bottom);
            } else if (Double.isNaN(last)) {
                graphics.MRY(x, fill ? bottom : y);
                if (fill) graphics.cfM(x, y);
            } else graphics.cfM(x, y);
            last = x;
        }
        if (fill) {
            if (Double.isFinite(last)) graphics.cfM(last, bottom);
            graphics.wGc();
        } else graphics.hbP();
    }
}
