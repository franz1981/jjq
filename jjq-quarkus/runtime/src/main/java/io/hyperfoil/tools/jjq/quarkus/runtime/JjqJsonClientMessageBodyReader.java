package io.hyperfoil.tools.jjq.quarkus.runtime;

import io.hyperfoil.tools.jjq.jakarta.JqBodyScratch;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqMapperException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.MessageBodyReader;
import org.jboss.resteasy.reactive.ClientWebApplicationException;

import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

/**
 * REST client reader of {@code quarkus.jjq.rest-replacement}. Errors keep
 * the contract of the Quarkus Jackson client reader: malformed JSON is a
 * {@link ClientWebApplicationException}, an unbindable document a
 * {@link ProcessingException}, and an empty entity is null.
 */
@Singleton
public class JjqJsonClientMessageBodyReader implements MessageBodyReader<Object> {

    private final JqMapper mapper;

    @Inject
    public JjqJsonClientMessageBodyReader(JqMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean isReadable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return JjqRestEntities.readable(type, mediaType);
    }

    @Override
    public Object readFrom(Class<Object> type, Type genericType, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, String> httpHeaders, InputStream entityStream) throws IOException {
        JqBodyScratch scratch = JqBodyScratch.acquire();
        try {
            int length = scratch.read(entityStream);
            return JjqRestEntities.read(mapper, type, genericType, scratch.bytes(), 0, length);
        } catch (JqMapperException e) {
            throw new ProcessingException(e);
        } catch (IllegalArgumentException e) {
            throw new ClientWebApplicationException(e, Response.Status.OK);
        } finally {
            scratch.release();
        }
    }
}
