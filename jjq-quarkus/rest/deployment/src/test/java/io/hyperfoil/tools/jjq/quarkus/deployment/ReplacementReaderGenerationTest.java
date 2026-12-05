package io.hyperfoil.tools.jjq.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.mapper.DirectReader;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqMapperException;
import io.hyperfoil.tools.jjq.mapper.MappingProfile;

/** Generated readers under the Quarkus Jackson 3 profile agree with the general binding. */
class ReplacementReaderGenerationTest {

    public record Ints(int[] values) {
    }

    public record MaybeInts(Optional<int[]> values) {
    }

    public record Point(int x, int y) {
    }

    public record Rejecting(int x) {
        static int constructions;

        public Rejecting {
            constructions++;
            throw new IllegalStateException("rejected");
        }
    }

    private final JqMapper jackson = JqMapper.builder().profile(MappingProfile.QUARKUS_JACKSON_3).build();

    private Map<String, byte[]> generate(Class<?> type) {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        JjqProcessor.generateDirectReader(classes::put, type, jackson.bindingSchemaFor(type));
        return classes;
    }

    @SuppressWarnings("unchecked")
    private static DirectReader<Object> define(Map<String, byte[]> classes) throws Throwable {
        return (DirectReader<Object>) DirectReaderGenerationTest.MethodhandlesLookupHolder.lookup()
                .defineClass(classes.values().iterator().next()).getDeclaredConstructor().newInstance();
    }

    private static byte[] utf8(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void nullElementOfAPrimitiveArrayIsNotZero() throws Throwable {
        DirectReader<Object> reader = define(generate(Ints.class));
        assertThrows(RuntimeException.class, () -> reader.read(utf8("{\"values\":[null]}"), jackson));
    }

    @Test
    void nullElementOfAnOptionalPrimitiveArrayIsNotZero() throws Throwable {
        DirectReader<Object> reader = define(generate(MaybeInts.class));
        assertThrows(RuntimeException.class, () -> reader.read(utf8("{\"values\":[null]}"), jackson));
    }

    @Test
    void constructorFailureIsABindingFailureAndRunsOnce() throws Throwable {
        JqMapper mapper = JqMapper.builder().profile(MappingProfile.QUARKUS_JACKSON_3)
                .registerDirectReader(define(generate(Rejecting.class))).build();
        Rejecting.constructions = 0;
        JqMapperException failure = assertThrows(JqMapperException.class,
                () -> mapper.fromJsonStrict(utf8("{\"x\":1}"), Rejecting.class));
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        assertEquals(1, Rejecting.constructions);
    }

}
