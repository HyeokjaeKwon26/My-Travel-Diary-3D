package com.traveler.engine;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Bounded preference and similarity signals. These cannot veto an explicit selection. */
public final class StorySignals {
    private StorySignals() {}
    public static int preference(String category, List<String> tags, Map<String, Integer> weights) {
        if (weights.isEmpty()) return 0;
        int total = 0;
        for (String tag : tags) {
            Integer value = weights.get("topic/" + tag);
            if (value != null) total += value;
        }
        Integer base = weights.get(category);
        return (base == null ? 0 : base) + Math.max(-70, Math.min(70,total));
    }

    /** Only down-rank similar framing when both visual and semantic evidence are present. */
    public static boolean related(long a, long b, Collection<String> left, Collection<String> right) {
        if (Long.bitCount(a ^ b) > 14 || left.size() < 2 || right.size() < 2) return false;
        int common = 0;
        for (String s : left) if (right.contains(s)) common++;
        return common >= 2 && common * 3 >= left.size() + right.size();
    }

    public static int contextBonus(int tier, boolean portrait, boolean sight, boolean distinct, boolean related) {
        int result = tier == 0 ? (sight ? 70 : 0) : tier == 2 ? (portrait ? 60 : 0) + (distinct ? 65 : 0) : 0;
        return result - (related ? (tier == 0 ? 240 : 155) : 0);
    }
}
