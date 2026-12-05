package io.hyperfoil.tools.jjq.value;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ByteBufferOwnershipTest {

    @Test
    void anAcquiredBufferIsNotHandedOutAgainBeforeItsRelease() {
        BytOutput outer = JqValues.acquireByteBuffer();
        outer.writeAsciiString("outer");
        BytOutput inner = JqValues.acquireByteBuffer();
        try {
            assertNotSame(outer, inner);
            assertEquals(5, outer.size());
        } finally {
            JqValues.discardByteBuffer(inner);
            JqValues.discardByteBuffer(outer);
        }
    }

    @Test
    void aFailedStreamWriteReturnsTheBufferToThePool() {
        BytOutput out = JqValues.acquireByteBuffer();
        OutputStream failing = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("closed");
            }
        };
        out.writeAsciiString("x");
        assertThrows(IOException.class, () -> JqValues.writeByteBuffer(out, failing));
        BytOutput next = JqValues.acquireByteBuffer();
        JqValues.discardByteBuffer(next);
        assertSame(out, next);
    }
}
