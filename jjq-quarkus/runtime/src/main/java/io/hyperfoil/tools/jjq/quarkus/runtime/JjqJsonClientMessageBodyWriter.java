package io.hyperfoil.tools.jjq.quarkus.runtime;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyWriter;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

/** REST client writer of {@code quarkus.jjq.rest-replacement}. */
@Singleton
public class JjqJsonClientMessageBodyWriter implements MessageBodyWriter<Object> {

    private final JqMapper mapper;

    @Inject
    public JjqJsonClientMessageBodyWriter(JqMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return JjqRestEntities.writeable(type);
    }

    @Override
    public void writeTo(Object value, Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream) throws IOException {
        Object contentType = httpHeaders.getFirst(HttpHeaders.CONTENT_TYPE);
        if (contentType == null || !contentType.toString().contains("json")) {
            httpHeaders.putSingle(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON);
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
