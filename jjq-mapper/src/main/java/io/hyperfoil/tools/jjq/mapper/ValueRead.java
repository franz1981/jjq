package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;

import java.lang.reflect.Type;

/**
 * Replay-safe decode of one value at a cursor. A plan exists only for
 * types whose typed decode runs user code at most in its final
 * construction, so a value outside the canonical fast path can restart
 * from its first byte through the tree conversion, and a failing
 * constructor is reported without constructing again.
 */
final class ValueRead {

    private static final DirectReadFallbackException FALLBACK = DirectReadFallbackException.INSTANCE;

    private final Type type;
    private final Class<?> raw;
    private final ReflectionDirectRead.Slot slot;
    private final ClassMapping<?> mapping;
    private final DirectReader<?> reader;

    private ValueRead(Type type, ReflectionDirectRead.Slot slot, ClassMapping<?> mapping, DirectReader<?> reader) {
        this.type = type;
        this.raw = TypeConverter.rawClass(type);
        this.slot = slot;
        this.mapping = mapping;
        this.reader = reader;
    }

    /** The plan for {@code valueType}, or null when its container stays on the tree path. */
    static ValueRead create(Type valueType, JqMapper mapper) {
        Class<?> valueRaw = TypeConverter.rawClass(valueType);
        TypeConverter.Kind kind = TypeConverter.resolveKind(valueRaw, valueType);
        if (kind == TypeConverter.Kind.RECORD
                || (kind == TypeConverter.Kind.DEFAULT && valueType instanceof Class<?>
                        && !valueRaw.isInterface() && TypeConverter.isPojoLike(valueRaw))) {
            DirectReader<?> reader = mapper.directReaderFor(valueRaw);
            Mapping<?> resolved = null;
            if (reader == null) {
                try {
                    resolved = mapper.getMapping(valueRaw);
                } catch (JqMapperException e) {
                    return null;
                }
                if (resolved instanceof GeneratedMapping<?> generated) reader = generated.directReader();
            }
            if (reader != null) {
                return bindsAtEnd(valueRaw, mapper) ? new ValueRead(valueType, null, null, reader) : null;
            }
            if (resolved instanceof ClassMapping<?> cm && cm.directReadBindsAtEnd(mapper)) {
                return new ValueRead(valueType, null, cm, null);
            }
            return null;
        }
        ReflectionDirectRead.Slot slot = ReflectionDirectRead.valueSlot(valueRaw, valueType);
        if (slot == null || !ReflectionDirectRead.runsNoUserCode(slot, mapper)) return null;
        return new ValueRead(valueType, slot, null, null);
    }

    /** True when a reader for {@code type} can only run user code in its final construction. */
    private static boolean bindsAtEnd(Class<?> type, JqMapper mapper) {
        BindingSchema schema;
        try {
            schema = BindingSchema.forType(type, mapper);
        } catch (JqMapperException e) {
            return false;
        }
        if (!schema.eligibleForDirectReader() || schema.anySetter() != null) return false;
        for (BindingSchema.Field field : schema.fields()) {
            if (field.usesProgram() || field.hasConverter() || field.hasFormatter()) return false;
            ReflectionDirectRead.Slot slot = ReflectionDirectRead.valueSlot(field.javaType(), field.genericType());
            if (slot == null || !ReflectionDirectRead.runsNoUserCode(slot, mapper)) return false;
        }
        return true;
    }

    /** True when decoding constructs nothing of the user's. */
    boolean runsNoUserCode() {
        return slot != null;
    }

    /**
     * Decode the value at the cursor.
     *
     * @param borrowed whether the cursor's array may be reused after the read
     */
    Object read(JqValues.JqCursor c, JqMapper mapper, boolean borrowed) {
        long mark = c.mark();
        try {
            return decode(c, mapper);
        } catch (DirectReadFallbackException e) {
            c.reset(mark);
            DecodeProbe.treeParse();
            JqValue tree = borrowed ? c.readValueDetached() : c.readValue();
            return TypeConverter.toJava(tree, raw, type, mapper);
        }
    }

    private Object decode(JqValues.JqCursor c, JqMapper mapper) {
        if (slot != null) {
            try {
                return ReflectionDirectRead.decode(c, slot, mapper);
            } catch (RuntimeException e) {
                throw FALLBACK;
            }
        }
        if (c.peekValue() == JqValues.JqCursor.ValueKind.NULL) {
            if (!c.readNull()) throw FALLBACK;
            return null;
        }
        if (mapping != null) return mapping.directReadValueAt(c, mapper);
        try {
            return reader.readAt(c, mapper);
        } catch (DirectReadFallbackException | JqMapperException e) {
            throw e;
        } catch (RuntimeException e) {
            throw DirectReader.constructionFailure(raw, e);
        }
    }
}
