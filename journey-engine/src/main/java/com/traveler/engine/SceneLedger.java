package com.traveler.engine;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/** A selected image is not fulfilled by scheduling alone. Call from the compositor. */
public final class SceneLedger {
    private final Set<String> expected, pending;

    public SceneLedger(Collection<String> expected) {
        this.expected = new LinkedHashSet<>(expected);
        pending = new LinkedHashSet<>(expected);
    }

    public boolean presented(String id, float opacity, boolean decoded) {
        if (!(opacity >= .01f) || !expected.contains(id)) return true;
        if (!decoded) return false;
        pending.remove(id);
        return true;
    }

    public Set<String> missing() { return new LinkedHashSet<>(pending); }
}
