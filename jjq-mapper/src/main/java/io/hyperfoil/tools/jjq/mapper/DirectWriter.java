package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.value.BytOutput;

/**
 * Build-time generated direct writer from a Java type to UTF-8 JSON bytes,
 * bypassing the {@code JqValue} tree.
 *
 * <p>Registered per exact class with
 * {@link JqMapper.Builder#registerDirectWriter(DirectWriter)}; the mapper's
 * byte API selects it before writing the value's first byte, for root
 * values and for collection, map and array elements alike, inside the
 * identity scope of the enclosing call. A writer has no fallback signal:
 * generate one only for types whose {@link BindingSchema} reports
 * {@link BindingSchema#eligibleForDirectWriter()} under the mapper's
 * profile, and emit exactly the properties of
 * {@link BindingSchema#serializationFields()} in that order.</p>
 *
 * <p>Instances are stateless and thread-safe.</p>
 *
 * @param <T> the written type
 */
public interface DirectWriter<T> {

    /**
     * The exact class this writer serializes.
     *
     * @return the written class
     */
    Class<T> type();

    /**
     * Append the JSON serialization of one non-null value.
     *
     * @param value  the value (never null)
     * @param out    the target byte buffer
     * @param mapper the application mapper, for nested values
     *               ({@link JqMapper#appendJsonBytes(Object, BytOutput)})
     */
    void write(T value, BytOutput out, JqMapper mapper);
}
