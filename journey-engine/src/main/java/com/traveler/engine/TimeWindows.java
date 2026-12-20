package com.traveler.engine;

import java.util.Arrays;

/** Inclusive intervals in ascending start order. End times may overlap or run backwards. */
public final class TimeWindows {
    private final long[] start, end, latest;
    private static final int[] NONE = new int[0];
    public TimeWindows(long[] starts, long[] ends) {
        if (starts.length != ends.length) throw new IllegalArgumentException("length");
        start = starts.clone();
        end = ends.clone();
        latest = new long[start.length];
        for (int i = 0; i < start.length; i++) {
            if (i > 0 && start[i] < start[i - 1]) throw new IllegalArgumentException("start order");
            latest[i] = i == 0 ? end[i] : Math.max(end[i], latest[i - 1]);
        }
    }
    public int[] intersect(long left, long right) {
        if (left > right || start.length == 0) return NONE;
        int lo = 0, hi = start.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (start[mid] <= right) lo = mid + 1;
            else hi = mid;
        }
        if (lo == 0 || latest[lo - 1] < left) return NONE;
        int[] hits = new int[2];
        int size = 0;
        for (int i = lo - 1; i >= 0 && latest[i] >= left; i--) {
            if (end[i] < left || end[i] < start[i]) continue;
            if (size == hits.length) hits = Arrays.copyOf(hits, size * 2);
            hits[size++] = i;
        }
        for (int i = 0; i < size / 2; i++) {
            int swap = hits[i];
            hits[i] = hits[size - 1 - i];
            hits[size - 1 - i] = swap;
        }
        return Arrays.copyOf(hits, size);
    }
}
