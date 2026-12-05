package io.hyperfoil.tools.jjq.mapper;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Counters for the slow decode routes, live only when the JVM starts with
 * {@code -Djjq.mapper.probe=true}; otherwise the guarded increments are
 * dead code.
 */
final class DecodeProbe {

    static final boolean ENABLED = Boolean.getBoolean("jjq.mapper.probe");
    /** {@code JqValue} trees parsed by the strict byte entry points (whole documents and single values). */
    static final AtomicLong TREE_PARSES = new AtomicLong();
    /** Elements stored through {@code java.lang.reflect.Array.set}. */
    static final AtomicLong REFLECTIVE_ARRAY_STORES = new AtomicLong();

    private DecodeProbe() {}

    static void treeParse() {
        if (ENABLED) TREE_PARSES.incrementAndGet();
    }
}
