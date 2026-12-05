package io.hyperfoil.tools.jjq.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.mapper.DirectReader;
import io.hyperfoil.tools.jjq.mapper.DirectWriter;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqMapperException;
import io.hyperfoil.tools.jjq.mapper.MappingProfile;
import io.hyperfoil.tools.jjq.mapper.jackson.JacksonAnnotationBridge;
import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;

/** Generated readers and writers of classes bound through an any-setter or an any-getter. */
class AnyMemberGenerationTest {

    public record Element(String name, int number, int group) {
        static int constructions;

        public Element {
            constructions++;
            if ("bad".equals(name)) {
                throw new IllegalStateException("bad");
            }
        }
    }

    public static class ElementTable {
        static int constructions;
        private final List<String> trace = new ArrayList<>();

        public ElementTable() {
            constructions++;
        }

        @JsonAnySetter
        public void put(String symbol, Element value) {
            if ("boom".equals(symbol)) {
                throw new IllegalStateException("boom");
            }
            trace.add(symbol + "=" + value);
        }
    }

    public static class ShellsTable {
        private final List<String> trace = new ArrayList<>();

        @JsonAnySetter
        public void put(String symbol, int[] value) {
            trace.add(symbol + "=" + Arrays.toString(value));
        }
    }

    public static class Unrepeatable {
        private int puts;

        @JsonAnySetter
        public void put(String symbol, int[] value) {
            puts++;
        }
    }

    public static class Extras {
        @JsonIgnore
        public int hidden;
        @JsonAnySetter
        Map<String, Integer> extras;
    }

    public static class Tagged {
        public int id = 7;
        private Map<String, int[]> rest;

        @JsonAnyGetter
        public Map<String, int[]> rest() {
            return rest;
        }
    }

    public static class Tags {
        @JsonAnyGetter
        public Map<String, Element> tags = new LinkedHashMap<>();
    }

    private static final String HYDROGEN = "{\"name\":\"Hydrogen\",\"number\":1,\"group\":1}";

    private final JqMapper jackson = jackson().build();
    private final JqMapper jjq = JqMapper.builder().bridge(new JacksonAnnotationBridge()).build();

    private static JqMapper.Builder jackson() {
        return JqMapper.builder().profile(MappingProfile.QUARKUS_JACKSON_3).bridge(new JacksonAnnotationBridge());
    }

    @BeforeEach
    void reset() {
        Element.constructions = 0;
        ElementTable.constructions = 0;
    }

    @SuppressWarnings("unchecked")
    private static DirectReader<Object> reader(JqMapper mapper, Class<?> type) throws Throwable {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        for (Class<?> helper : JjqProcessor.nestedHelperTypes(type, mapper.bindingSchemaFor(type), mapper)) {
            JjqProcessor.generateDirectReader(classes::put, helper, mapper.bindingSchemaFor(helper));
        }
        JjqProcessor.generateDirectReader(classes::put, type, mapper.bindingSchemaFor(type));
        Class<?> last = null;
        for (byte[] bytes : classes.values()) {
            try {
                last = DirectReaderGenerationTest.MethodhandlesLookupHolder.lookup().defineClass(bytes);
            } catch (LinkageError alreadyDefined) {
                last = null;
            }
        }
        String name = JjqProcessor.directReaderClassNameFor(type.getName());
        return (DirectReader<Object>) (last != null ? last : Class.forName(name)).getDeclaredConstructor()
                .newInstance();
    }

    private static byte[] utf8(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void everyMemberReachesTheTypedSetterWithoutTheMapper() throws Throwable {
        byte[] padded = utf8("}}{\"H\":" + HYDROGEN + ",\"He\":null,\"H\":" + HYDROGEN.replace("1,", "2,") + "}{{");
        ElementTable elements = (ElementTable) reader(jackson, ElementTable.class)
                .read(padded, 2, padded.length - 4, null);
        assertEquals(List.of("H=" + new Element("Hydrogen", 1, 1), "He=null", "H=" + new Element("Hydrogen", 2, 1)),
                elements.trace);
        ShellsTable shells = (ShellsTable) reader(jackson, ShellsTable.class)
                .read(utf8("{\"H\":[1],\"Na\":[2,8,1],\"Xx\":null}"), null);
        assertEquals(List.of("H=[1]", "Na=[2, 8, 1]", "Xx=null"), shells.trace);
    }

    @Test
    void repeatedMemberIsRejectedOutsideTheJacksonProfile() throws Throwable {
        DirectReader<Object> reader = reader(jjq, Unrepeatable.class);
        assertThrows(RuntimeException.class, () -> reader.read(utf8("{\"a\":[1],\"a\":[2]}"), jjq));
        assertEquals(2, ((Unrepeatable) reader.read(utf8("{\"a\":[1],\"b\":[2]}"), jjq)).puts);
    }

    @Test
    void valueOffTheCanonicalPathIsConvertedOnItsOwnUnderTheProfile() throws Throwable {
        ElementTable table = (ElementTable) reader(jackson, ElementTable.class).read(utf8(
                "{\"a\":{\"name\":\"x\",\"name\":\"y\",\"number\":1,\"group\":1},\"b\":" + HYDROGEN + "}"), jackson);
        assertEquals(List.of("a=" + new Element("y", 1, 1), "b=" + new Element("Hydrogen", 1, 1)), table.trace);
        assertEquals(1, ElementTable.constructions);
    }

    @Test
    void nullElementOfAPrimitiveArrayValueIsNotZero() throws Throwable {
        DirectReader<Object> reader = reader(jackson, ShellsTable.class);
        assertThrows(RuntimeException.class, () -> reader.read(utf8("{\"a\":[null]}"), jackson));
    }

    @Test
    void failingSetterEndsTheReadWithoutASecondInstance() throws Throwable {
        JqMapper mapper = jackson().registerDirectReader(reader(jackson, ElementTable.class)).build();
        JqMapperException failure = assertThrows(JqMapperException.class, () -> mapper.fromJsonStrict(
                utf8("{\"ok\":" + HYDROGEN + ",\"boom\":" + HYDROGEN + "}"), ElementTable.class));
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        assertTrue(failure.getMessage().contains("boom"), failure.getMessage());
        assertEquals(1, ElementTable.constructions);
    }

    @Test
    void failingValueConstructorRunsOnce() throws Throwable {
        JqMapper mapper = jackson().registerDirectReader(reader(jackson, ElementTable.class)).build();
        assertThrows(JqMapperException.class, () -> mapper.fromJsonStrict(
                utf8("{\"x\":{\"name\":\"bad\",\"number\":1,\"group\":1}}"), ElementTable.class));
        assertEquals(1, Element.constructions);
        assertEquals(1, ElementTable.constructions);
    }

    @Test
    void malformedInputAfterABoundMemberIsASyntaxError() throws Throwable {
        JqMapper mapper = jackson().registerDirectReader(reader(jackson, ElementTable.class)).build();
        assertThrows(IllegalArgumentException.class, () -> mapper.fromJsonStrict(
                utf8("{\"ok\":" + HYDROGEN + ",\"x\":{\"name\":\"bad\",\"number\":1,\"group\":1},\"y\":}"),
                ElementTable.class));
        assertEquals(1, ElementTable.constructions);
    }

    @Test
    void mapFieldIsCreatedOnTheFirstMemberAndIgnoredNamesAreSkipped() throws Throwable {
        DirectReader<Object> reader = reader(jackson, Extras.class);
        Extras extras = (Extras) reader.read(utf8("{\"a\":1,\"hidden\":{\"deep\":[1]},\"b\":null,\"c\":3}"), jackson);
        assertEquals(Arrays.asList("a=1", "b=null", "c=3"),
                extras.extras.entrySet().stream().map(Object::toString).toList());
        assertNull(((Extras) reader.read(utf8("{}"), jackson)).extras);
    }

    @Test
    void anyGetterEntriesFollowThePropertiesAndANullMapAddsNothing() throws Throwable {
        Tagged tagged = new Tagged();
        tagged.rest = new LinkedHashMap<>();
        tagged.rest.put("a\"b", new int[] { 1, 2 });
        tagged.rest.put("c", null);
        DirectWriter<Object> writer = writer(Tagged.class);
        assertEquals(JqValues.parse("{\"id\":7,\"a\\\"b\":[1,2],\"c\":null}"), JqValues.parse(written(writer, tagged)));
        tagged.rest = null;
        assertEquals("{\"id\":7}", written(writer, tagged));
        Tags tags = new Tags();
        tags.tags.put("H", new Element("Hydrogen", 1, 1));
        tags.tags.put("He", null);
        assertEquals(JqValues.parse("{\"H\":" + HYDROGEN + ",\"He\":null}"), JqValues.parse(written(writer(Tags.class), tags)));
    }

    @Test
    void valueTypesOfAnyMembersAreReached() {
        Map<Class<?>, JjqEntityTypes.Usage> read = new LinkedHashMap<>();
        JjqEntityTypes.reach(ElementTable.class, true, jackson, read);
        assertTrue(read.get(Element.class).read);
        Map<Class<?>, JjqEntityTypes.Usage> write = new LinkedHashMap<>();
        JjqEntityTypes.reach(Tags.class, false, jackson, write);
        assertTrue(write.get(Element.class).write);
    }

    @SuppressWarnings("unchecked")
    private DirectWriter<Object> writer(Class<?> type) throws Throwable {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        JjqEndpointBindingsProcessor.generateDirectWriter(classes::put, type, jackson.bindingSchemaFor(type));
        return (DirectWriter<Object>) DirectReaderGenerationTest.MethodhandlesLookupHolder.lookup()
                .defineClass(classes.values().iterator().next()).getDeclaredConstructor().newInstance();
    }

    private String written(DirectWriter<Object> writer, Object value) {
        BytOutput out = new BytOutput(64);
        writer.write(value, out, jackson);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
