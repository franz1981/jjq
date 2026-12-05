package io.hyperfoil.tools.jjq.quarkus.runtime;

import io.hyperfoil.tools.jjq.mapper.DirectReadFallbackException;
import io.hyperfoil.tools.jjq.mapper.JqMapperException;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.hyperfoil.tools.jjq.value.ParseOptions;

/**
 * Failure paths of the generated {@code _DirectReader} classes that bind
 * while they read: once the instance exists, a read returns it or throws.
 */
public final class JjqDirectReads {

    private JjqDirectReads() {}

    /** The failure of one entry, carrying its key. */
    public static RuntimeException entryFailure(Class<?> type, String key, Throwable failure) {
        if (failure instanceof JqMapperException mapped) {
            return mapped.prependPath(key);
        }
        if (failure instanceof DirectReadFallbackException || failure instanceof IllegalArgumentException) {
            return (RuntimeException) failure;
        }
        return new JqMapperException("Failed to apply any-setter for key '" + key + "' on " + type.getName(),
                failure).prependPath(key);
    }

    /** The failure of a read whose instance was already constructed: malformed input is reported first. */
    public static RuntimeException afterConstruction(RuntimeException failure, Class<?> type, byte[] json,
            int offset, int length, ParseOptions options) {
        JqValues.parseStrict(json, offset, length, options);
        if (failure instanceof DirectReadFallbackException) {
            return new JqMapperException("Cannot bind " + type.getName()
                    + ": document left the direct path after construction").afterUserCode();
        }
        return failure instanceof JqMapperException mapped ? mapped.afterUserCode() : failure;
    }
}
