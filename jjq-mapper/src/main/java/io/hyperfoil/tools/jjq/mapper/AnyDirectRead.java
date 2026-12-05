package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.hyperfoil.tools.jjq.value.ParseOptions;

import java.lang.invoke.MethodHandle;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Direct decode plan for a root document bound to a no-arg POJO with an
 * any-setter: the instance is constructed first and every member is
 * bound in the document's order, each key going to its property, to the
 * skip list or to the any-setter.
 *
 * <p>User code runs while the document is read, so nothing here is
 * replayed: once the instance exists the read returns it or throws. A
 * value outside the canonical fast path is converted through the tree on
 * its own, before the member that receives it is called. Malformed input
 * is reported before any binding failure, as on the tree path.</p>
 */
final class AnyDirectRead {

    private static final DirectReadFallbackException FALLBACK = DirectReadFallbackException.INSTANCE;
    private static final int SKIP = -1;

    private final Class<?> type;
    private final MethodHandle constructor;
    private final AnyMembers.Setter setter;
    private final ValueRead extra;
    private final FieldMapping[] fields;
    private final ValueRead[] fieldReads;
    private final Map<String, Integer> names;
    private final long requiredBits;

    private AnyDirectRead(Class<?> type, MethodHandle constructor, AnyMembers.Setter setter, ValueRead extra,
                          FieldMapping[] fields, ValueRead[] fieldReads, Map<String, Integer> names,
                          long requiredBits) {
        this.type = type;
        this.constructor = constructor;
        this.setter = setter;
        this.extra = extra;
        this.fields = fields;
        this.fieldReads = fieldReads;
        this.names = names;
        this.requiredBits = requiredBits;
    }

    /** The plan, or null when the tree path keeps binding {@code type}. */
    static AnyDirectRead create(Class<?> type, MethodHandle constructor, AnyMembers.Setter setter,
                                FieldMapping[] deser, Set<String> claimed, Set<String> required, JqMapper mapper) {
        ValueRead extra = null;
        if (!setter.untyped()) {
            extra = ValueRead.create(setter.valueType, mapper);
            if (extra == null) return null;
        }
        if (deser.length > Long.SIZE) return null;
        ValueRead[] reads = new ValueRead[deser.length];
        Map<String, Integer> names = new HashMap<>();
        long requiredBits = 0L;
        for (String name : claimed) names.put(name, SKIP);
        for (int i = 0; i < deser.length; i++) {
            FieldMapping field = deser[i];
            if (field.isIgnored() || field.skipDeserialize()) continue;
            if (field.usesProgram() || field.hasCustomConverter() || field.hasFormatter() || field.isStringShaped()) {
                return null;
            }
            reads[i] = ValueRead.create(field.genericType(), mapper);
            if (reads[i] == null) return null;
            names.put(field.jsonName(), i);
            if (field.aliases() != null) {
                for (String alias : field.aliases()) names.put(alias, i);
            }
            if (required.contains(field.jsonName())) requiredBits |= 1L << i;
        }
        return new AnyDirectRead(type, constructor, setter, extra, deser, reads,
                names.isEmpty() ? null : names, requiredBits);
    }

    /**
     * Decode one document.
     *
     * @throws DirectReadFallbackException before the instance is constructed
     */
    Object read(byte[] json, int offset, int length, JqMapper mapper, boolean borrowed) {
        ParseOptions options = mapper.parseOptions();
        JqValues.JqCursor c = JqValues.strictCursor(json, offset, length, options);
        if (!c.beginDocument() || !c.beginObject()) throw FALLBACK;
        Object instance;
        try {
            instance = constructor.invoke();
        } catch (Throwable t) {
            throw ClassMapping.constructionFailure(type, null, t);
        }
        boolean rejectDuplicates = options.duplicatePolicy() == ParseOptions.DuplicatePolicy.REJECT;
        Set<String> extras = null;
        long seen = 0L;
        try {
            while (c.nextField()) {
                String key = c.readObjectKey();
                if (key == null || !c.expectColon()) throw FALLBACK;
                Integer known = names == null ? null : names.get(key);
                try {
                    if (known == null) {
                        if (rejectDuplicates) {
                            if (extras == null) extras = new HashSet<>();
                            if (!extras.add(key)) throw FALLBACK;
                        }
                        Object value;
                        if (extra != null) {
                            value = extra.read(c, mapper, borrowed);
                        } else {
                            DecodeProbe.treeParse();
                            value = setter.convert(borrowed ? c.readValueDetached() : c.readValue(), mapper);
                        }
                        try {
                            setter.apply(instance, key, value);
                        } catch (JqMapperException e) {
                            throw e;
                        } catch (Throwable t) {
                            throw new JqMapperException("Failed to apply any-setter for key '" + key
                                    + "' on " + type.getName(), t);
                        }
                    } else if (known == SKIP) {
                        c.readValue();
                    } else {
                        int index = known;
                        if (rejectDuplicates && (seen & (1L << index)) != 0L) throw FALLBACK;
                        seen |= 1L << index;
                        fields[index].writeValue(instance, fieldReads[index].read(c, mapper, borrowed));
                    }
                } catch (JqMapperException e) {
                    throw e.prependPath(key);
                }
            }
            if (!c.endInput()) throw FALLBACK;
        } catch (DirectReadFallbackException e) {
            RootMapRead.requireWellFormed(json, offset, length, options);
            throw new JqMapperException("Cannot bind " + type.getName()
                    + ": document left the direct path after construction").afterUserCode();
        } catch (JqMapperException | IllegalArgumentException e) {
            RootMapRead.requireWellFormed(json, offset, length, options);
            throw e instanceof JqMapperException mapped ? mapped.afterUserCode() : e;
        }
        long missing = requiredBits & ~seen;
        if (missing != 0L) {
            String wire = fields[Long.numberOfTrailingZeros(missing)].jsonName();
            throw new JqMapperException("Missing required field \"" + wire + "\" for "
                    + type.getSimpleName()).prependPath(wire).afterUserCode();
        }
        return instance;
    }
}
