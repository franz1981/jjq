package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.value.JqValues;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RootMapReadTest {

    public record Element(String name, int number, int group) {}

    static final AtomicInteger CONSTRUCTED = new AtomicInteger();

    public record Counted(int n) {
        public Counted {
            CONSTRUCTED.incrementAndGet();
            if (n < 0) throw new IllegalStateException("negative");
        }
    }

    public record Outer(Counted inner, int n) {}

    public static class Bean {
        public String name;
        public int number;
    }

    static Map<String, Element> elements;
    static Map<String, int[]> shells;
    static Map<String, Counted> counted;
    static Map<String, Outer> outers;
    static Map<String, Bean> beans;

    private static Type type(String field) {
        try {
            return RootMapReadTest.class.getDeclaredField(field).getGenericType();
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] payload(String name) throws IOException {
        try (InputStream in = RootMapReadTest.class.getResourceAsStream("/payloads/" + name)) {
            return in.readAllBytes();
        }
    }

    private static byte[] utf8(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private final JqMapper mapper = JqMapper.create();

    private Object viaTree(String json, Type type) {
        return mapper.fromJqValue(JqValues.parseStrict(utf8(json)), type);
    }

    @BeforeEach
    void reset() {
        assertTrue(DecodeProbe.ENABLED, "run with -Djjq.mapper.probe=true");
        DecodeProbe.TREE_PARSES.set(0);
        DecodeProbe.REFLECTIVE_ARRAY_STORES.set(0);
        CONSTRUCTED.set(0);
    }

    @Test
    void realPayloadsDecodeWithoutTreeAndWithoutReflectiveStores() throws IOException {
        Map<String, Element> table = mapper.fromJsonStrict(payload("element.json"), type("elements"));
        Map<String, int[]> shellTable = mapper.fromJsonStrict(payload("shells.json"), type("shells"));

        assertEquals(0, DecodeProbe.TREE_PARSES.get());
        assertEquals(0, DecodeProbe.REFLECTIVE_ARRAY_STORES.get());
        assertSame(LinkedHashMap.class, table.getClass());
        assertEquals(119, table.size());
        assertEquals("H", table.keySet().iterator().next());
        assertEquals(new Element("Helium", 2, 18), table.get("He"));
        assertEquals(119, shellTable.size());
        assertArrayEquals(new int[] {2, 8, 18, 32, 32, 18, 8}, shellTable.get("Og"));
    }

    @Test
    void probeCountsTreeParsesAndReflectiveStores() {
        mapper.fromJsonStrict(utf8("{\"H\":{\"name\":\"Hydrogen\",\"number\":\"1\",\"group\":1}}"), type("elements"));
        assertEquals(1, DecodeProbe.TREE_PARSES.get());
        mapper.fromJqValue(JqValues.parseStrict(utf8("[\"x\",\"y\"]")), (Type) String[].class);
        assertEquals(2, DecodeProbe.REFLECTIVE_ARRAY_STORES.get());
    }

    @Test
    void treeConversionFillsPrimitiveArraysWithoutReflectiveStores() {
        int[] viaTree = (int[]) mapper.fromJqValue(JqValues.parseStrict(utf8("[1,2,3]")), (Type) int[].class);
        assertArrayEquals(new int[] {1, 2, 3}, viaTree);
        assertEquals(0, DecodeProbe.REFLECTIVE_ARRAY_STORES.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "null",
            "{\"He\":null}",
            "{\"He\":[]}",
            "{\"H\\u0065\":[2]}",
            "{\"He\":null,\"He\":[2]}",
            "{\"H\":[1],\"He\":[2,\"x\"]}",
            "[1]",
            "{\"He\":[2]} {}",
            "{\"H\":[1}",
    })
    void intArrayMapBindsOrFailsLikeTheTreePath(String json) {
        Object expected;
        try {
            expected = viaTree(json, type("shells"));
        } catch (RuntimeException treeFailure) {
            RuntimeException direct = assertThrows(treeFailure.getClass(),
                    () -> mapper.fromJsonStrict(utf8(json), type("shells")));
            assertEquals(treeFailure.getMessage(), direct.getMessage());
            return;
        }
        Map<String, int[]> actual = mapper.fromJsonStrict(utf8(json), type("shells"));
        if (expected == null) {
            assertNull(actual);
            return;
        }
        Map<?, ?> tree = (Map<?, ?>) expected;
        assertEquals(List.copyOf(tree.keySet()), List.copyOf(actual.keySet()));
        for (var entry : actual.entrySet()) {
            assertArrayEquals((int[]) tree.get(entry.getKey()), entry.getValue());
        }
    }

    @Test
    void lateNonCanonicalValueDoesNotRebindEarlierValues() {
        Map<String, Counted> map = mapper.fromJsonStrict(
                utf8("{\"a\":{\"n\":1},\"b\":{\"n\":\"2\"},\"c\":{\"n\":3}}"), type("counted"));
        assertEquals(Map.of("a", new Counted(1), "b", new Counted(2), "c", new Counted(3)), map);
        assertEquals(3 + 3, CONSTRUCTED.get());
    }

    @Test
    void failingConstructorRunsOnceAndReportsTheKey() {
        String json = "{\"a\":{\"n\":1},\"b\":{\"n\":-1}}";
        JqMapperException tree = assertThrows(JqMapperException.class, () -> viaTree(json, type("counted")));
        CONSTRUCTED.set(0);
        JqMapperException direct = assertThrows(JqMapperException.class,
                () -> mapper.fromJsonStrict(utf8(json), type("counted")));
        assertEquals(2, CONSTRUCTED.get());
        assertEquals(tree.getMessage(), direct.getMessage());
        assertTrue(direct.getMessage().contains("b"), direct.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"a\":{\"n\":1},\"b\":{\"n\":2} x",
            "{\"a\":{\"n\":1},\"b\":{\"n\":-1},\"c\":}",
    })
    void malformedInputAfterBoundValuesFailsLikeTheTreePath(String json) {
        IllegalArgumentException tree = assertThrows(IllegalArgumentException.class,
                () -> JqValues.parseStrict(utf8(json)));
        RuntimeException direct = assertThrows(RuntimeException.class,
                () -> mapper.fromJsonStrict(utf8(json), type("counted")));
        assertSame(IllegalArgumentException.class, direct.getClass());
        assertEquals(tree.getMessage(), direct.getMessage());
    }

    @Test
    void valuesWithNestedMappedObjectsNeverConstructTwice() {
        Map<String, Outer> map = mapper.fromJsonStrict(
                utf8("{\"a\":{\"inner\":{\"n\":1},\"n\":\"7\"}}"), type("outers"));
        assertEquals(new Outer(new Counted(1), 7), map.get("a"));
        assertEquals(1 + 1, CONSTRUCTED.get());
    }

    @Test
    void registeredValueReaderDecodesMapValues() {
        AtomicInteger reads = new AtomicInteger();
        DirectReader<Element> reader = new DirectReader<>() {
            @Override
            public Class<Element> type() {
                return Element.class;
            }

            @Override
            public Element read(byte[] json, JqMapper m) {
                throw DirectReadFallbackException.INSTANCE;
            }

            @Override
            public Object readAt(JqValues.JqCursor cursor, JqMapper m) {
                reads.incrementAndGet();
                if (!cursor.beginObject() || cursor.nextField()) throw DirectReadFallbackException.INSTANCE;
                return new Element("stub", 0, 0);
            }
        };
        JqMapper registered = JqMapper.builder().registerDirectReader(reader).build();
        Map<String, Element> map = registered.fromJsonStrict(utf8("{\"a\":{},\"b\":{}}"), type("elements"));
        assertEquals(2, reads.get());
        assertEquals(new Element("stub", 0, 0), map.get("b"));
    }

    @Test
    void unannotatedBeanValuesDecodeWithoutTree() {
        Map<String, Bean> map = mapper.fromJsonStrict(
                utf8("{\"H\":{\"name\":\"Hydrogen\",\"number\":1}}"), type("beans"));
        assertEquals("Hydrogen", map.get("H").name);
        assertEquals(1, map.get("H").number);
        assertEquals(0, DecodeProbe.TREE_PARSES.get());
    }

    public record Shell(int[] values) {}

    @Test
    void unclosedArrayInARecordFieldIsMalformed() {
        IllegalArgumentException tree = assertThrows(IllegalArgumentException.class,
                () -> io.hyperfoil.tools.jjq.value.JqValues.parseStrict(utf8("{\"values\":[1}")));
        IllegalArgumentException direct = assertThrows(IllegalArgumentException.class,
                () -> mapper.fromJsonStrict(utf8("{\"values\":[1}"), Shell.class));
        assertEquals(tree.getMessage(), direct.getMessage());
    }

    @Test
    void documentOnlyValueReaderLeavesTheMapToTheGeneralPath() {
        DirectReader<Element> documentOnly = new DirectReader<>() {
            @Override
            public Class<Element> type() {
                return Element.class;
            }

            @Override
            public Element read(byte[] json, JqMapper m) {
                throw DirectReadFallbackException.INSTANCE;
            }
        };
        JqMapper registered = JqMapper.builder().registerDirectReader(documentOnly).build();
        byte[] json = utf8("{\"He\":{\"name\":\"Helium\",\"number\":2,\"group\":18}}");
        assertEquals(mapper.<Map<String, Element>>fromJsonStrict(json, type("elements")),
                registered.<Map<String, Element>>fromJsonStrict(json, type("elements")));
    }

    @Test
    void intArraysOfEveryLengthAcrossTheLocalAndGrowthBoundaries() {
        for (int length = 0; length <= 33; length++) {
            int[] expected = new int[length];
            StringBuilder json = new StringBuilder("{\"k\":[");
            for (int i = 0; i < length; i++) {
                expected[i] = (i + 1) * 7 - length;
                json.append(i == 0 ? "" : ",").append(expected[i]);
            }
            Map<String, int[]> decoded = mapper.fromJsonStrict(utf8(json.append("]}").toString()), type("shells"));
            assertArrayEquals(expected, decoded.get("k"), "length " + length);
        }
        assertEquals(0, DecodeProbe.TREE_PARSES.get());
    }

    private static long allocatedByOneDecode(JqMapper m, byte[] json) {
        var threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long before = threads.getCurrentThreadAllocatedBytes();
        m.fromJsonStrict(json, type("shells"));
        return threads.getCurrentThreadAllocatedBytes() - before;
    }

    @Test
    void aRepeatedDocumentShapeAllocatesNoIntermediateTables() throws IOException {
        byte[] shellsDoc = payload("shells.json");
        for (int i = 0; i < 3000; i++) mapper.fromJsonStrict(shellsDoc, type("shells"));
        long withoutHint = Long.MAX_VALUE;
        long withHint = Long.MAX_VALUE;
        for (int i = 0; i < 5; i++) {
            mapper.fromJsonStrict(utf8("{}"), type("shells"));
            withoutHint = Math.min(withoutHint, allocatedByOneDecode(mapper, shellsDoc));
            withHint = Math.min(withHint, allocatedByOneDecode(mapper, shellsDoc));
        }
        assertTrue(withHint < withoutHint, withHint + " < " + withoutHint);
    }

    @Test
    void theSizeHintIsCapped() {
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < 1025; i++) json.append(i == 0 ? "" : ",").append("\"k").append(i).append("\":[]");
        mapper.fromJsonStrict(utf8(json.append('}').toString()), type("shells"));
        assertEquals(1024, mapper.rootMapPlan(type("shells")).expectedEntries());
    }
}
