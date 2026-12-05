package io.hyperfoil.tools.jjq.quarkus.rest.runtime;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqRestEntities;
import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import org.jboss.resteasy.reactive.server.spi.ResteasyReactiveResourceInfo;
import org.jboss.resteasy.reactive.server.spi.ServerMessageBodyWriter;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

/**
 * Server writer of {@code quarkus.jjq.rest-replacement}: every JSON
 * response entity is serialized by the application mapper.
 */
@Singleton
public class JjqJsonServerMessageBodyWriter implements ServerMessageBodyWriter<Object> {

    private final JqMapper mapper;

    @Inject
    public JjqJsonServerMessageBodyWriter(JqMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, ResteasyReactiveResourceInfo resourceInfo,
            MediaType mediaType) {
        return JjqRestEntities.writeable(type);
    }

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return JjqRestEntities.writeable(type);
    }

    @Override
    public void writeResponse(Object value, Type genericType, ServerRequestContext context) throws IOException {
        if (value == null) {
            context.serverResponse().end();
            return;
        }
        BytOutput out = JqValues.acquireByteBuffer();
        try {
            JjqRestEntities.write(mapper, value, out);
            JjqVertxBuffers.endResponse(out, context);
        } catch (Throwable t) {
            JqValues.discardByteBuffer(out);
            throw t;
        }
    }

    @Override
    public void writeTo(Object value, Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream) throws IOException {
        if (value == null) {
            return;
        }
        BytOutput out = JqValues.acquireByteBuffer();
        try {
            JjqRestEntities.write(mapper, value, out);
            JqValues.writeByteBuffer(out, entityStream);
        } catch (Throwable t) {
            JqValues.discardByteBuffer(out);
            throw t;
        }
    }
}
