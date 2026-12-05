package io.hyperfoil.tools.jjq.quarkus.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

import io.hyperfoil.tools.jjq.jakarta.JqMappedMessageBodyReader;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyReader;

/**
 * Reader of Vert.x {@link JsonObject} and {@link JsonArray} entities in
 * {@code quarkus.jjq.rest-replacement}: they keep the Vert.x JSON codec,
 * as with the Quarkus Jackson providers, instead of binding as beans.
 */
public class JjqVertxJsonMessageBodyReader implements MessageBodyReader<Object> {

    @Override
    public boolean isReadable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return vertxJson(type);
    }

    @Override
    public Object readFrom(Class<Object> type, Type genericType, Annotation[] annotations, MediaType mediaType,
            MultivaluedMap<String, String> httpHeaders, InputStream entityStream) throws IOException {
        return decode(type, JqMappedMessageBodyReader.readAllBytes(entityStream));
    }

    public static boolean vertxJson(Class<?> type) {
        return JsonObject.class.isAssignableFrom(type) || JsonArray.class.isAssignableFrom(type);
    }

    /** @param json an array the entity may keep */
    protected static Object decode(Class<?> type, byte[] json) {
        Buffer buffer = Buffer.buffer(json);
        return JsonArray.class.isAssignableFrom(type) ? new JsonArray(buffer) : new JsonObject(buffer);
    }
}
