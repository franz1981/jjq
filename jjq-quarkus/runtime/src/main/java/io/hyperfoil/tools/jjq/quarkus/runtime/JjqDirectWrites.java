package io.hyperfoil.tools.jjq.quarkus.runtime;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.TypeConverter;
import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Property value emitters called by the generated {@code _DirectWriter}
 * classes: one per conversion kind, each writing what the mapper's own
 * class mapping writes for that kind.
 */
public final class JjqDirectWrites {

    private JjqDirectWrites() {}

    public static void string(BytOutput out, String value) {
        JqValues.appendJsonString(out, value);
    }

    public static void integral(BytOutput out, long value) {
        out.writeLong(value);
    }

    public static void integral(BytOutput out, int value) {
        out.writeLong(value);
    }

    public static void integral(BytOutput out, short value) {
        out.writeLong(value);
    }

    public static void integral(BytOutput out, byte value) {
        out.writeLong(value);
    }

    public static void integral(BytOutput out, Number value) {
        if (value == null) out.writeNull();
        else out.writeLong(value.longValue());
    }

    public static void floating(BytOutput out, double value) {
        out.writeDouble(value);
    }

    public static void floating(BytOutput out, float value) {
        out.writeDouble(value);
    }

    public static void floating(BytOutput out, Number value) {
        if (value == null) out.writeNull();
        else out.writeDouble(value.doubleValue());
    }

    public static void bool(BytOutput out, boolean value) {
        if (value) out.writeTrue();
        else out.writeFalse();
    }

    public static void bool(BytOutput out, Boolean value) {
        if (value == null) out.writeNull();
        else bool(out, value.booleanValue());
    }

    public static void character(BytOutput out, char value) {
        JqValues.appendJsonString(out, String.valueOf(value));
    }

    public static void text(BytOutput out, Object value) {
        if (value == null) out.writeNull();
        else JqValues.appendJsonString(out, value.toString());
    }

    public static void ints(BytOutput out, int[] values) {
        if (values == null) {
            out.writeNull();
            return;
        }
        out.writeByte('[');
        for (int i = 0; i < values.length; i++) {
            if (i > 0) out.writeByte(',');
            out.writeLong(values[i]);
        }
        out.writeByte(']');
    }

    public static void longs(BytOutput out, long[] values) {
        if (values == null) {
            out.writeNull();
            return;
        }
        out.writeByte('[');
        for (int i = 0; i < values.length; i++) {
            if (i > 0) out.writeByte(',');
            out.writeLong(values[i]);
        }
        out.writeByte(']');
    }

    public static void mapped(BytOutput out, Object value, JqMapper mapper) {
        mapper.appendJsonBytes(value, out);
    }

    public static void collection(BytOutput out, Object value, JqMapper mapper) {
        if (value == null) out.writeNull();
        else if (value instanceof List<?> || value instanceof Set<?>) {
            mapper.appendJsonArrayBytes((Collection<?>) value, out);
        } else tree(out, value, mapper);
    }

    public static void map(BytOutput out, Map<?, ?> value, JqMapper mapper) {
        if (value == null) out.writeNull();
        else mapper.appendJsonMapBytes(value, out);
    }

    /** The entries of an any-getter map, flattened into the enclosing object. */
    public static void entries(BytOutput out, Map<?, ?> entries, JqMapper mapper, boolean separate) {
        if (entries == null) return;
        for (Map.Entry<?, ?> entry : entries.entrySet()) {
            if (separate) out.writeByte(',');
            separate = true;
            JqValues.appendJsonString(out, String.valueOf(entry.getKey()));
            out.writeByte(':');
            mapper.appendJsonBytes(entry.getValue(), out);
        }
    }

    public static void optional(BytOutput out, Optional<?> value, JqMapper mapper) {
        if (value == null || value.isEmpty()) out.writeNull();
        else mapper.appendJsonBytes(value.get(), out);
    }

    public static void tree(BytOutput out, Object value, JqMapper mapper) {
        TypeConverter.toJqValue(value, mapper).appendToBytes(out);
    }
}
