package io.hyperfoil.tools.jjq.jakarta;

import java.io.IOException;
import java.io.InputStream;

import io.hyperfoil.tools.jjq.value.HybridPool;

/**
 * A pooled array holding one entity body for the duration of a
 * synchronous decode, so that a reader does not allocate an array per
 * body. The holder is exclusive to its borrower, nested decodes on the
 * same thread included, and must be released exactly once, after the
 * decode: nothing the decode returns may reference {@link #bytes()}.
 */
public final class JqBodyScratch {

    /** Larger arrays serve their body and are not kept. */
    static final int MAX_RETAINED = 1 << 20;

    private static final HybridPool<JqBodyScratch> POOL = new HybridPool<>(JqBodyScratch::new,
            scratch -> scratch.bytes.length <= MAX_RETAINED);

    private byte[] bytes = new byte[1024];

    private JqBodyScratch() {
    }

    public static JqBodyScratch acquire() {
        return POOL.acquireExclusive();
    }

    public void release() {
        POOL.releaseExclusive(this);
    }

    /** The current array; replaced when {@link #ensure} or {@link #read} needs a larger one. */
    public byte[] bytes() {
        return bytes;
    }

    /** An array of at least {@code capacity} bytes; earlier contents are not kept. */
    public byte[] ensure(int capacity) {
        if (bytes.length < capacity) {
            bytes = new byte[capacity];
        }
        return bytes;
    }

    /**
     * Drain the stream into {@link #bytes()}.
     *
     * @return the body's length
     */
    public int read(InputStream in) throws IOException {
        return IoSupport.readInto(this, in);
    }

    byte[] grow(int used) {
        return bytes = java.util.Arrays.copyOf(bytes, used + (used >> 1) + 64);
    }
}
