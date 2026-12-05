package io.hyperfoil.tools.jjq.mapper;

/**
 * Binding semantics a {@link JqMapper} applies, selected once per mapper
 * with {@link JqMapper.Builder#profile(MappingProfile)}.
 */
public enum MappingProfile {

    /** jjq's native semantics (the default; behavior of every existing mapper). */
    JJQ,

    /**
     * Input compatibility with the Jackson 3 mapper Quarkus 4 configures by
     * default (oracle: jackson-databind 3.1.8): JSON null and absent
     * creator values fail for primitive targets (including primitive array
     * elements), numbers with a fraction truncate into integral targets,
     * and duplicate object keys keep the last value. Unknown names in an
     * explicit property order are ignored instead of rejected; output
     * order is otherwise jjq's. Compile-time generated mappings carry
     * native semantics and are not used under this profile.
     */
    QUARKUS_JACKSON_3
}
