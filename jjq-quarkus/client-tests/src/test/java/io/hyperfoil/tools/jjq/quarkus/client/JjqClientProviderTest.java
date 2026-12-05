package io.hyperfoil.tools.jjq.quarkus.client;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqJsonClientMessageBodyWriter;
import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedHashMap;

class JjqClientProviderTest {

    private final JqMapper mapper = JqMapper.create();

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
                assertThrows(IOException.class, () -> new JjqJsonClientMessageBodyWriter(mapper).writeTo(
                        Map.of("a", 1), Map.class, Map.class, null, MediaType.APPLICATION_JSON_TYPE,
                        new MultivaluedHashMap<>(), broken));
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
}
