package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.hyperfoil.tools.jjq.value.ParseOptions;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Direct decode plan for a root {@code Map<String, V>} document: keys and
 * values come from one {@link JqValues.JqCursor} without a document tree,
 * and the value decoder is resolved once, when the plan is created.
 *
 * <p>A plan exists only for value types whose decode runs user code at
 * most in its final construction (scalars, primitive arrays, collections
 * of those, and mapped types made of them). That makes every fallback
 * replayable: a value outside the canonical fast path restarts from its
 * first byte through the tree conversion, values already bound are kept,
 * and a failing constructor is reported without constructing again.
 * Errors keep the tree path's precedence, malformed input before binding
 * failures.</p>
 */
final class RootMapRead {

    private static final DirectReadFallbackException FALLBACK = DirectReadFallbackException.INSTANCE;

    private final Type mapType;
    private final ValueRead value;

    private RootMapRead(Type mapType, ValueRead value) {
        this.mapType = mapType;
        this.value = value;
    }

    private static final int MAX_EXPECTED_ENTRIES = 1024;

    /** Entry count of the last decoded document, as a sizing hint; a stale read only costs a resize. */
    private int expectedEntries;

    int expectedEntries() {
        return expectedEntries;
    }

    /** The plan for {@code type}, or null when the tree path keeps serving it. */
    static RootMapRead create(Type type, JqMapper mapper) {
        if (!(type instanceof ParameterizedType pt)) return null;
        Type raw = pt.getRawType();
        if (raw != Map.class && raw != LinkedHashMap.class && raw != HashMap.class) return null;
        Type[] args = pt.getActualTypeArguments();
        if (args.length != 2 || args[0] != String.class) return null;
        ValueRead value = ValueRead.create(args[1], mapper);
        return value == null ? null : new RootMapRead(type, value);
    }

    /**
     * Decode one document.
     *
     * @return the map, or null for an empty or JSON-null document
     * @throws DirectReadFallbackException before any value was bound, to
     *         bind the whole document through the tree instead
     */
    Object read(byte[] json, int offset, int length, JqMapper mapper, boolean borrowed) {
        ParseOptions options = mapper.parseOptions();
        boolean keepLast = options.duplicatePolicy() == ParseOptions.DuplicatePolicy.KEEP_LAST;
        JqValues.JqCursor c = JqValues.strictCursor(json, offset, length, options);
        if (!c.beginDocument()) return null;
        if (!c.beginObject()) throw FALLBACK;
        int expected = expectedEntries;
        LinkedHashMap<String, Object> map = expected == 0
                ? new LinkedHashMap<>() : LinkedHashMap.newLinkedHashMap(expected);
        boolean bound = false;
        try {
            while (c.nextField()) {
                String key = c.readObjectKey();
                if (key == null || !c.expectColon() || (!keepLast && map.containsKey(key))) throw FALLBACK;
                Object value;
                try {
                    value = this.value.read(c, mapper, borrowed);
                } catch (JqMapperException e) {
                    throw e.prependPath(key);
                }
                bound |= value != null && !this.value.runsNoUserCode();
                map.put(key, value);
            }
            if (!c.endInput()) throw FALLBACK;
            int size = map.size();
            if (size != expected) expectedEntries = Math.min(size, MAX_EXPECTED_ENTRIES);
            return map;
        } catch (DirectReadFallbackException e) {
            if (!bound) throw e;
            requireWellFormed(json, offset, length, options);
            throw new JqMapperException("Cannot bind " + mapType.getTypeName()
                    + ": document left the direct path after values were bound");
        } catch (JqMapperException | IllegalArgumentException e) {
            requireWellFormed(json, offset, length, options);
            throw e;
        }
    }

    /** Malformed input wins over any binding failure, as on the tree path. */
    static void requireWellFormed(byte[] json, int offset, int length, ParseOptions options) {
        DecodeProbe.treeParse();
        JqValues.parseStrict(json, offset, length, options);
    }
}
