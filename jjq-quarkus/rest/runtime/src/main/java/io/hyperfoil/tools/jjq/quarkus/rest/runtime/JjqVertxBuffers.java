package io.hyperfoil.tools.jjq.quarkus.rest.runtime;

import io.hyperfoil.tools.jjq.jakarta.JqBodyScratch;
import io.hyperfoil.tools.jjq.jakarta.JqMappedMessageBodyReader;
import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.netty.buffer.ByteBuf;
import io.quarkus.vertx.utils.NoBoundChecksBuffer;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.impl.buffer.VertxByteBufAllocator;
import io.vertx.ext.web.RequestBody;
import org.jboss.resteasy.reactive.server.spi.ServerHttpResponse;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;
import org.jboss.resteasy.reactive.server.vertx.VertxResteasyReactiveRequestContext;

import java.io.IOException;

/**
 * Shared Vert.x buffer helpers for jjq's Quarkus REST server writers and
 * readers: single-copy direct {@link ByteBuf} response handoff and
 * single-copy buffered request reads without intermediate stream wrappers.
 */
final class JjqVertxBuffers {

    /** Fallback header name for non-Vert.x ServerHttpResponse implementations. */
    private static final CharSequence CONTENT_LENGTH = "Content-Length";

    private JjqVertxBuffers() {}

    /**
     * Finish the HTTP response from jjq's pooled {@link BytOutput}, which
     * this method returns to its pool exactly once, whether or not the
     * response can be ended. On Vert.x, copies once straight into a pooled
     * direct Netty {@link ByteBuf} wrapped in {@link NoBoundChecksBuffer}
     * so Vert.x sets {@code content-length} automatically with its
     * pre-hashed header constant.
     */
    static void endResponse(BytOutput out, ServerRequestContext context) {
        ServerHttpResponse response = context.serverResponse();
        if (response instanceof VertxResteasyReactiveRequestContext vertxCtx) {
            ByteBuf direct;
            try {
                int len = out.size();
                direct = VertxByteBufAllocator.POOLED_ALLOCATOR.directBuffer(len);
                try {
                    direct.writeBytes(out.rawBytes(), 0, len);
                } catch (Throwable t) {
                    direct.release();
                    throw t;
                }
            } finally {
                JqValues.discardByteBuffer(out);
            }
            end(vertxCtx.unwrap(HttpServerResponse.class), direct);
        } else {
            byte[] body = JqValues.releaseByteBuffer(out);
            response.setResponseHeader(CONTENT_LENGTH, Integer.toString(body.length));
            response.end(body);
        }
    }

    /**
     * Hand a direct buffer to the response, which owns it from the moment
     * it is marked ended. A response that refuses the buffer, because it
     * had ended already or fails before ending, leaves it to this method;
     * a failure after that point (an end handler, say) does not.
     */
    static void end(HttpServerResponse response, ByteBuf direct) {
        boolean ended = response.ended();
        try {
            response.end(new NoBoundChecksBuffer(direct));
        } catch (Throwable t) {
            if (ended || !response.ended()) {
                direct.release();
            }
            throw t;
        }
    }

    /**
     * Read the full request body into a single byte array. When Vert.x has
     * already buffered the body on the {@code RoutingContext} and no filter
     * has installed a custom {@code InputStream}, reads directly from the
     * Vert.x {@link Buffer} — avoiding {@code createInputStream()}'s extra
     * {@code ByteArrayInputStream} wrapper and copy.
     */
    static byte[] readBodyBytes(ServerRequestContext context) throws IOException {
        if (context instanceof VertxResteasyReactiveRequestContext vertxCtx
                && !vertxCtx.hasInputStream()) {
            RequestBody body = vertxCtx.getContext().body();
            if (body != null) {
                Buffer buf = body.buffer();
                if (buf != null) {
                    return buf.getBytes();
                }
            }
        }
        return JqMappedMessageBodyReader.readAllBytes(context.getInputStream());
    }

    /**
     * {@link #readBodyBytes} into a borrowed scratch.
     *
     * @return the number of bytes read into the scratch's array
     */
    static int readBody(ServerRequestContext context, JqBodyScratch scratch) throws IOException {
        if (context instanceof VertxResteasyReactiveRequestContext vertxCtx
                && !vertxCtx.hasInputStream()) {
            RequestBody body = vertxCtx.getContext().body();
            if (body != null) {
                Buffer buf = body.buffer();
                if (buf != null) {
                    int length = buf.length();
                    buf.getBytes(0, length, scratch.ensure(length), 0);
                    return length;
                }
            }
        }
        return scratch.read(context.getInputStream());
    }
}
