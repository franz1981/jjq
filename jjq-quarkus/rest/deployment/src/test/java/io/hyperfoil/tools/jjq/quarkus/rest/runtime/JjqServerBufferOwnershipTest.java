package io.hyperfoil.tools.jjq.quarkus.rest.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.jboss.resteasy.reactive.server.spi.ServerHttpResponse;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.vertx.core.http.HttpServerResponse;

/**
 * A pooled output goes back to its pool exactly once and a direct buffer
 * is released by exactly one owner, whichever step of a write fails.
 */
class JjqServerBufferOwnershipTest {

    private static final OutputStream BROKEN = new OutputStream() {
        @Override
        public void write(int b) throws IOException {
            throw new IOException("broken");
        }
    };

    private final JqMapper mapper = JqMapper.create();

    /** On a virtual thread a pool entry released twice is handed to two borrowers. */
    private static void assertOutputReleasedOnce(Executable failingWrite) throws InterruptedException {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread.ofVirtual().start(() -> {
            try {
                assertThrows(Exception.class, failingWrite);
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

    private static ServerRequestContext contextFailingAtEnd() {
        ServerHttpResponse response = (ServerHttpResponse) Proxy.newProxyInstance(
                JjqServerBufferOwnershipTest.class.getClassLoader(), new Class<?>[] { ServerHttpResponse.class },
                (proxy, method, args) -> {
                    if (method.getName().equals("end")) {
                        throw new IllegalStateException("response ended");
                    }
                    return proxy;
                });
        return (ServerRequestContext) Proxy.newProxyInstance(JjqServerBufferOwnershipTest.class.getClassLoader(),
                new Class<?>[] { ServerRequestContext.class }, (proxy, method, args) -> response);
    }

    @Test
    void replacementWriterInterceptorPath() throws InterruptedException {
        assertOutputReleasedOnce(() -> new JjqJsonServerMessageBodyWriter(mapper).writeTo(Map.of("a", 1), Map.class,
                Map.class, null, null, null, BROKEN));
    }

    @Test
    void replacementWriterResponsePath() throws InterruptedException {
        assertOutputReleasedOnce(() -> new JjqJsonServerMessageBodyWriter(mapper).writeResponse(Map.of("a", 1),
                Map.class, contextFailingAtEnd()));
    }

    @Test
    void mappedWriterInterceptorPath() throws InterruptedException {
        assertOutputReleasedOnce(() -> new JjqServerMessageBodyWriter(mapper).writeTo(Map.of("a", 1), Map.class,
                Map.class, null, null, null, BROKEN));
    }

    @Test
    void mappedWriterResponsePath() throws InterruptedException {
        assertOutputReleasedOnce(() -> new JjqServerMessageBodyWriter(mapper).writeResponse(Map.of("a", 1),
                Map.class, contextFailingAtEnd()));
    }

    private static HttpServerResponse response(AtomicBoolean ended, InvocationHandler end) {
        return (HttpServerResponse) Proxy.newProxyInstance(JjqServerBufferOwnershipTest.class.getClassLoader(),
                new Class<?>[] { HttpServerResponse.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "ended" -> ended.get();
                    case "end" -> end.invoke(proxy, method, args);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    void bufferRejectedBeforeTheHandoffIsReleased() {
        ByteBuf direct = Unpooled.directBuffer(8);
        HttpServerResponse rejecting = response(new AtomicBoolean(true), (proxy, method, args) -> {
            throw new IllegalStateException("Response has already been written");
        });
        assertThrows(IllegalStateException.class, () -> JjqVertxBuffers.end(rejecting, direct));
        assertEquals(0, direct.refCnt());
    }

    @Test
    void bufferHandedOffBelongsToTheTransportWhenAHandlerFails() {
        ByteBuf direct = Unpooled.directBuffer(8);
        AtomicBoolean ended = new AtomicBoolean();
        HttpServerResponse failingLate = response(ended, (proxy, method, args) -> {
            ended.set(true);
            throw new IllegalStateException("end handler failed");
        });
        try {
            assertThrows(IllegalStateException.class, () -> JjqVertxBuffers.end(failingLate, direct));
            assertEquals(1, direct.refCnt());
        } finally {
            direct.release(direct.refCnt());
        }
    }
}
