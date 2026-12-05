package io.hyperfoil.tools.jjq.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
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

    public record Refusing(int x) {
        static int constructions;

        public Refusing {
            constructions++;
            throw new IllegalArgumentException("refused");
        }
    }

    public record Holder(Refusing inner) {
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

    @Test
    @SuppressWarnings("unchecked")
    void nestedConstructorRefusingItsArgumentsRunsOnce() throws Throwable {
        Map<String, byte[]> classes = generate(Refusing.class);
        JjqProcessor.generateDirectReader(classes::put, Holder.class, jackson.bindingSchemaFor(Holder.class));
        DirectReader<Object> holder = null;
        for (byte[] bytes : classes.values()) {
            holder = (DirectReader<Object>) DirectReaderGenerationTest.MethodhandlesLookupHolder.lookup()
                    .defineClass(bytes).getDeclaredConstructor().newInstance();
        }
        JqMapper mapper = JqMapper.builder().profile(MappingProfile.QUARKUS_JACKSON_3)
                .registerDirectReader(holder).build();
        Refusing.constructions = 0;
        assertThrows(JqMapperException.class,
                () -> mapper.fromJsonStrict(utf8("{\"inner\":{\"x\":1}}"), Holder.class));
        assertEquals(1, Refusing.constructions);
    }

    @Test
    void documentReadersDecodeASliceInPlace() throws Throwable {
        Map<String, byte[]> element = generate(Point.class);
        String elementReader = JjqProcessor.directReaderClassNameFor(Point.class.getName());
        Map<String, byte[]> list = new LinkedHashMap<>();
        JjqProcessor.generateDirectListReader(list::put, Point.class, elementReader);
        Map<String, byte[]> array = new LinkedHashMap<>();
        JjqProcessor.generateDirectArrayReader(array::put, Point.class, elementReader);
        DirectReader<Object> point = define(element);
        point.getClass().getDeclaredMethod("read", byte[].class, int.class, int.class, JqMapper.class);
        define(list).getClass().getDeclaredMethod("read", byte[].class, int.class, int.class, JqMapper.class);
        define(array).getClass().getDeclaredMethod("read", byte[].class, int.class, int.class, JqMapper.class);
        byte[] padded = utf8("}}{\"x\":1,\"y\":2}{{");
        assertEquals(new Point(1, 2), point.read(padded, 2, padded.length - 4, jackson));
    }
}
