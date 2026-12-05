package io.hyperfoil.tools.jjq.jakarta;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;

class JqBodyBufferTest {

    @Test
    void failedStreamWriteReleasesTheOutputOnce() throws InterruptedException {
        OutputStream broken = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("broken");
            }
        };
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread.ofVirtual().start(() -> {
            try {
                assertThrows(IOException.class, () -> new JqMappedMessageBodyWriter().writeTo(Map.of("a", 1),
                        Map.class, Map.class, null, null, null, broken));
                BytOutput first = JqValues.acquireByteBuffer();
                BytOutput second = JqValues.acquireByteBuffer();
                assertNotSame(first, second);
            } catch (Throwable t) {
                failure.set(t);
            }
        }).join();
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
    }

    private static InputStream unsized(byte[] body) {
        return new FilterInputStream(new ByteArrayInputStream(body)) {
            @Override
            public int available() {
                return 0;
            }
        };
    }

    @Test
    void scratchGrowsPastAWrongSizeHint() throws IOException {
        byte[] body = new byte[5000];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) i;
        }
        JqBodyScratch scratch = JqBodyScratch.acquire();
        try {
            int length = scratch.read(unsized(body));
            assertArrayEquals(body, Arrays.copyOf(scratch.bytes(), length));
        } finally {
            scratch.release();
        }
    }

    @Test
    void scratchIsReusedAfterReleaseAndExclusiveWhileHeld() {
        JqBodyScratch outer = JqBodyScratch.acquire();
        JqBodyScratch nested = JqBodyScratch.acquire();
        assertNotSame(outer, nested);
        nested.release();
        outer.release();
        JqBodyScratch next = JqBodyScratch.acquire();
        assertSame(outer, next);
        next.release();
    }

    @Test
    void oversizedScratchIsNotKept() throws IOException {
        JqBodyScratch large = JqBodyScratch.acquire();
        large.read(new ByteArrayInputStream(new byte[JqBodyScratch.MAX_RETAINED + 1]));
        large.release();
        JqBodyScratch next = JqBodyScratch.acquire();
        assertNotSame(large, next);
        next.release();
    }
}
