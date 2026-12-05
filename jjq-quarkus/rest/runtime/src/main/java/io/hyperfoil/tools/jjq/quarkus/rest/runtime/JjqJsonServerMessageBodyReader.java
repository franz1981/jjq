package io.hyperfoil.tools.jjq.quarkus.rest.runtime;

import io.hyperfoil.tools.jjq.jakarta.JqBadRequestException;
import io.hyperfoil.tools.jjq.jakarta.JqBodyScratch;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqMapperException;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqRestEntities;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import org.jboss.resteasy.reactive.server.spi.ResteasyReactiveResourceInfo;
import org.jboss.resteasy.reactive.server.spi.ServerMessageBodyReader;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;

import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

/**
 * Server reader of {@code quarkus.jjq.rest-replacement}: every JSON request
 * entity binds through the application mapper, and malformed or unbindable
 * input is a 400 ({@code JqBadRequestException}).
 */
@Singleton
public class JjqJsonServerMessageBodyReader implements ServerMessageBodyReader<Object> {

    private final JqMapper mapper;

    @Inject
    public JjqJsonServerMessageBodyReader(JqMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean isReadable(Class<?> type, Type genericType, ResteasyReactiveResourceInfo resourceInfo,
            MediaType mediaType) {
        return JjqRestEntities.readable(type, mediaType);
    }

    @Override
    public boolean isReadable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return JjqRestEntities.readable(type, mediaType);
    }

    @Override
    public Object readFrom(Class<Object> type, Type genericType, MediaType mediaType, ServerRequestContext context)
            throws IOException {
        JqBodyScratch scratch = JqBodyScratch.acquire();
        try {
            int length = JjqVertxBuffers.readBody(context, scratch);
            return decode(type, genericType, scratch.bytes(), length);
        } finally {
            scratch.release();
        }
    }

    @Override
    public Object readFrom(Class<Object> type, Type genericType, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, String> httpHeaders, InputStream entityStream) throws IOException {
        JqBodyScratch scratch = JqBodyScratch.acquire();
        try {
            int length = scratch.read(entityStream);
            return decode(type, genericType, scratch.bytes(), length);
        } finally {
            scratch.release();
        }
    }

    private Object decode(Class<?> type, Type genericType, byte[] json, int length) {
        try {
            return JjqRestEntities.read(mapper, type, genericType, json, 0, length);
        } catch (IllegalArgumentException e) {
            throw JqBadRequestException.of("Invalid JSON request body", e);
        } catch (JqMapperException e) {
            throw JqBadRequestException.of("Cannot bind JSON request body", e);
        }
    }
}
