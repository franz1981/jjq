package io.hyperfoil.tools.jjq.quarkus.rest.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

import org.jboss.resteasy.reactive.server.spi.ResteasyReactiveResourceInfo;
import org.jboss.resteasy.reactive.server.spi.ServerMessageBodyReader;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;

import io.hyperfoil.tools.jjq.jakarta.JqBadRequestException;
import io.hyperfoil.tools.jjq.jakarta.JqMappedMessageBodyReader;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqVertxJsonMessageBodyReader;
import io.vertx.core.json.DecodeException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;

/** Server side of {@link JjqVertxJsonMessageBodyReader}: malformed JSON is a 400. */
public class JjqVertxJsonServerMessageBodyReader extends JjqVertxJsonMessageBodyReader
        implements ServerMessageBodyReader<Object> {

    @Override
    public boolean isReadable(Class<?> type, Type genericType, ResteasyReactiveResourceInfo resourceInfo,
            MediaType mediaType) {
        return vertxJson(type);
    }

    @Override
    public Object readFrom(Class<Object> type, Type genericType, MediaType mediaType, ServerRequestContext context)
            throws IOException {
        return decodeRequest(type, JjqVertxBuffers.readBodyBytes(context));
    }

    @Override
    public Object readFrom(Class<Object> type, Type genericType, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, String> httpHeaders, InputStream entityStream) throws IOException {
        return decodeRequest(type, JqMappedMessageBodyReader.readAllBytes(entityStream));
    }

    private static Object decodeRequest(Class<?> type, byte[] json) {
        try {
            return decode(type, json);
        } catch (DecodeException e) {
            throw JqBadRequestException.of("Invalid JSON request body", e);
        }
    }
}
