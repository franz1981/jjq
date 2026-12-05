package io.hyperfoil.tools.jjq.quarkus.runtime;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.value.BytOutput;
import jakarta.ws.rs.core.MediaType;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;

/**
 * The JSON entity contract of {@code quarkus.jjq.rest-replacement}, shared
 * by the server and client providers and by both of their entry points.
 * It follows the Quarkus REST Jackson providers: every type is written,
 * every type but {@code String} is read, and a {@code String} entity is
 * written as is.
 */
public final class JjqRestEntities {

    private JjqRestEntities() {}

    public static boolean writeable(Class<?> type) {
        return true;
    }

    public static boolean readable(Class<?> type, MediaType mediaType) {
        if (mediaType == null || type == String.class) {
            return false;
        }
        String subtype = mediaType.getSubtype().toLowerCase(Locale.ROOT);
        boolean application = "application".equals(mediaType.getType().toLowerCase(Locale.ROOT));
        return application && "json".equals(subtype) || subtype.endsWith("+json") || "x-ndjson".equals(subtype)
                || mediaType.isWildcardSubtype() && (mediaType.isWildcardType() || application);
    }

    /** Binds a region of a borrowed array; the result does not reference it. */
    public static Object read(JqMapper mapper, Class<?> type, Type genericType, byte[] json, int offset,
            int length) {
        return mapper.fromJsonStrict(json, offset, length, genericType != null ? genericType : type);
    }

    public static void write(JqMapper mapper, Object value, BytOutput out) {
        if (value instanceof String text) {
            out.writeBytes(text.getBytes(StandardCharsets.UTF_8));
        } else if (value instanceof Collection<?> collection) {
            mapper.appendJsonArrayBytes(collection, out);
        } else if (value instanceof Map<?, ?> map) {
            mapper.appendJsonMapBytes(map, out);
        } else if (value instanceof Object[] array) {
            mapper.appendJsonArrayBytes(array, out);
        } else {
            mapper.appendJsonBytes(value, out);
        }
    }
}
