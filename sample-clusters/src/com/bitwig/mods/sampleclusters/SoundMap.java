package com.bitwig.mods.sampleclusters;

import java.util.List;

/** Direct PCA of acoustic descriptors; no category anchors or landmark interpolation. */
final class SoundMap {
    private final boolean nativeFeatures;
    private final double[] mean, deviation, first, second;
    private final double centerX, centerY, scale;

    record Position(double x, double y) {}

    SoundMap(List<Galaxy.Point> points) {
        nativeFeatures = points.stream().anyMatch(p -> p.sound() != null && p.sound().nativeFeatures());
        int dimensions = nativeFeatures ? 9 : 38;
        mean = new double[dimensions];
        deviation = new double[dimensions];
        int count = 0;
        for (var point : points) {
            if (!eligible(point.sound())) continue;
            float[] vector = point.sound().mapVector();
            count++;
            for (int i = 0; i < dimensions; i++) {
                double delta = vector[i] - mean[i];
                mean[i] += delta / count;
                deviation[i] += delta * (vector[i] - mean[i]);
            }
        }
        for (int i = 0; i < dimensions; i++) deviation[i] = Math.max(.05,
                Math.sqrt(deviation[i] / Math.max(1, count)));
        var covariance = new double[dimensions][dimensions];
        for (var point : points) {
            if (!eligible(point.sound())) continue;
            double[] vector = normalized(point.sound());
            for (int i = 0; i < dimensions; i++) {
                for (int j = 0; j <= i; j++) covariance[i][j] += vector[i] * vector[j];
            }
        }
        for (int i = 0; i < dimensions; i++) {
            for (int j = 0; j <= i; j++) covariance[j][i] = covariance[i][j] /= Math.max(1, count);
        }
        var basis = eigenvectors(covariance);
        first = basis[0];
        second = basis[1];
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        for (var point : points) {
            if (!eligible(point.sound())) continue;
            double[] vector = normalized(point.sound());
            double px = dot(vector, first), py = dot(vector, second);
            minX = Math.min(minX, px); maxX = Math.max(maxX, px);
            minY = Math.min(minY, py); maxY = Math.max(maxY, py);
        }
        centerX = count == 0 ? 0 : (minX + maxX) / 2;
        centerY = count == 0 ? 0 : (minY + maxY) / 2;
        scale = count == 0 ? 1 : .86 / Math.max(.1, Math.max(maxX - minX, maxY - minY));
    }

    Position position(Sound sound, long order) {
        // Legacy descriptors have a different schema. Never compare unrelated dimensions.
        if (!eligible(sound)) return MapLayout.ENVELOPE.position(sound);
        double[] vector = normalized(sound);
        return new Position(.5 + (dot(vector, first) - centerX) * scale,
                .5 - (dot(vector, second) - centerY) * scale);
    }

    private boolean eligible(Sound sound) {
        return sound != null && sound.nativeFeatures() == nativeFeatures;
    }

    private double[] normalized(Sound sound) {
        float[] raw = sound.mapVector();
        var result = new double[raw.length];
        for (int i = 0; i < raw.length; i++) result[i] = (raw[i] - mean[i]) / deviation[i];
        return result;
    }

    private static double dot(double[] a, double[] b) {
        double result = 0;
        for (int i = 0; i < a.length; i++) result += a[i] * b[i];
        return result;
    }

    /** Jacobi diagonalization also handles rank-one and identical-sample libraries. */
    private static double[][] eigenvectors(double[][] matrix) {
        int size = matrix.length;
        var basis = new double[size][size];
        for (int i = 0; i < size; i++) basis[i][i] = 1;
        for (int iteration = 0; iteration < 50 * size * size; iteration++) {
            int p = 0, q = 1;
            for (int i = 0; i < size; i++) {
                for (int j = i + 1; j < size; j++) {
                    if (Math.abs(matrix[i][j]) > Math.abs(matrix[p][q])) { p = i; q = j; }
                }
            }
            if (Math.abs(matrix[p][q]) < 1e-10) break;
            double angle = .5 * Math.atan2(2 * matrix[p][q], matrix[q][q] - matrix[p][p]);
            double c = Math.cos(angle), s = Math.sin(angle);
            double pp = matrix[p][p], qq = matrix[q][q], pq = matrix[p][q];
            matrix[p][p] = c * c * pp - 2 * s * c * pq + s * s * qq;
            matrix[q][q] = s * s * pp + 2 * s * c * pq + c * c * qq;
            matrix[p][q] = matrix[q][p] = 0;
            for (int i = 0; i < size; i++) {
                if (i != p && i != q) {
                    double ip = matrix[i][p], iq = matrix[i][q];
                    matrix[i][p] = matrix[p][i] = c * ip - s * iq;
                    matrix[i][q] = matrix[q][i] = s * ip + c * iq;
                }
                double ip = basis[i][p], iq = basis[i][q];
                basis[i][p] = c * ip - s * iq;
                basis[i][q] = s * ip + c * iq;
            }
        }
        int a = 0, b = 1;
        for (int i = 1; i < size; i++) if (matrix[i][i] > matrix[a][a]) a = i;
        if (a == b) b = 0;
        for (int i = 0; i < size; i++) if (i != a && matrix[i][i] > matrix[b][b]) b = i;
        var result = new double[2][size];
        for (int axis = 0; axis < 2; axis++) {
            int column = axis == 0 ? a : b;
            int strongest = 0;
            for (int i = 1; i < size; i++) if (Math.abs(basis[i][column]) > Math.abs(basis[strongest][column])) strongest = i;
            double sign = basis[strongest][column] < 0 ? -1 : 1;
            for (int i = 0; i < size; i++) result[axis][i] = basis[i][column] * sign;
        }
        return result;
    }
}
