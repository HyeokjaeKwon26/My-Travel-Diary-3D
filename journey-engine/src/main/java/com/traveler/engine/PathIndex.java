package com.traveler.engine;

import java.util.Arrays;
import java.util.List;

/**
 * One pass over a route. Callers supply immutable points in order and the same spherical
 * metric for both tests. Prefix lengths are created only when needed, on the matching thread.
 */
public final class PathIndex<P> {
    public interface Metric<P> {
        double distance(P a, P b);
        double edge(P query, P a, P b);
        P interpolate(P a, P b, double fraction);
    }

    private final List<P> points;
    private final Metric<P> metric;
    private double[] lengths;

    public PathIndex(List<P> points, Metric<P> metric) {
        if (points.isEmpty()) throw new IllegalArgumentException("No route points");
        this.points = points;
        this.metric = metric;
    }

    private double[] cumulative() {
        if (lengths == null) {
            double[] out = new double[points.size()];
            for (int i = 1; i < out.length; i++) {
                out[i] = out[i - 1] + metric.distance(points.get(i - 1), points.get(i));
            }
            lengths = out;
        }
        return lengths;
    }

    public boolean near(P photo, double limit) {
        int last = points.size() - 1;
        if (last == 0) return metric.distance(photo, points.get(0)) <= limit;
        // Short legs amortize a smaller block over just a few photos.
        int block = last < 128 ? 8 : 32;
        for (int begin = 0; begin < last; begin += block) {
            int end = Math.min(begin + block, last);
            // Arc length bounds the distance to any point of this block, even at the date line.
            if (last > 16) {
                double[] prefix = cumulative();
                double width = prefix[end] - prefix[begin];
                double distance = metric.distance(photo, points.get(begin));
                if (distance <= limit) return true;
                if (width < 10_000_000 && distance > limit + width + 1)
                    continue;
            }
            for (int i = begin; i < end; i++) {
                if (metric.edge(photo, points.get(i), points.get(i + 1)) <= limit) return true;
            }
        }
        return false;
    }

    public P atFraction(double fraction) {
        double[] prefix = cumulative();
        double distance = prefix[prefix.length - 1] * Math.max(0, Math.min(1, fraction));
        int i = Arrays.binarySearch(prefix, distance);
        if (i >= 0) return points.get(i);
        int b = -i - 1;
        if (b <= 0) return points.get(0);
        if (b >= prefix.length) return points.get(prefix.length - 1);
        return metric.interpolate(points.get(b - 1), points.get(b),
                (distance - prefix[b - 1]) / (prefix[b] - prefix[b - 1]));
    }
}
