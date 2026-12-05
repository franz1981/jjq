package io.hyperfoil.tools.jjq.quarkus.runtime;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyWriter;

/** Writer counterpart of {@link JjqVertxJsonMessageBodyReader}. */
public class JjqVertxJsonMessageBodyWriter implements MessageBodyWriter<Object> {

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return JjqVertxJsonMessageBodyReader.vertxJson(type);
    }

    @Override
    public void writeTo(Object value, Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream) throws IOException {
        entityStream.write(encode(value));
    }

    protected static byte[] encode(Object value) {
        return (value instanceof JsonArray array ? array.toBuffer() : ((JsonObject) value).toBuffer()).getBytes();
    }
}
