package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.value.JqValues;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class AnySetterDirectReadTest {

    public record Element(String name, int number, int group) {}

    public abstract static class SymbolTable<V> {
        private String[] symbols = new String[128];
        private V[] values;
        private int size;
        private int puts;

        int puts() {
            return puts;
        }

        protected SymbolTable(V[] values) {
            this.values = values;
        }

        protected final void append(String symbol, V value) {
            puts++;
            if (size == symbols.length) {
                symbols = Arrays.copyOf(symbols, size * 2);
                values = Arrays.copyOf(values, size * 2);
            }
            symbols[size] = symbol;
            values[size++] = value;
        }

        @JqAnyGetter
        public final Map<String, V> entries() {
            Map<String, V> entries = new LinkedHashMap<>();
            for (int i = 0; i < size; i++) entries.put(symbols[i], values[i]);
            return entries;
        }
    }

    public static final class ElementTable extends SymbolTable<Element> {
        public ElementTable() {
            super(new Element[128]);
        }

        @JqAnySetter
        public void put(String symbol, Element value) {
            append(symbol, value);
        }
    }

    public static final class ShellsTable extends SymbolTable<int[]> {
        public ShellsTable() {
            super(new int[128][]);
        }

        @JqAnySetter
        public void put(String symbol, int[] value) {
            append(symbol, value);
        }
    }

    static int constructed;

    public record Counted(String name, int number) {
        public Counted {
            constructed++;
            if (number < 0) throw new IllegalStateException("negative");
        }
    }

    /** Known properties, an alias, an ignored name and a typed any-setter, all recording their calls. */
    public static class Traced {
        public final List<String> trace = new ArrayList<>();
        @JqIgnore
        public int hidden = 7;

        @JqAlias("alt")
        private int known;

        public void setKnown(int known) {
            trace.add("known=" + known);
        }

        @JqAnySetter
        public void extra(String key, Counted value) {
            if (key.equals("boom")) throw new IllegalStateException("handler");
            trace.add(key + "=" + value);
        }
    }

    public static class Raw {
        public final Map<String, io.hyperfoil.tools.jjq.value.JqValue> seen = new LinkedHashMap<>();

        @JqAnySetter
        public void extra(String key, io.hyperfoil.tools.jjq.value.JqValue value) {
            seen.put(key, value);
        }
    }

    public static class GenericBase<V> {
        public final List<Object> values = new ArrayList<>();

        @JqAnySetter
        public void extra(String key, V value) {
            values.add(value);
        }
    }

    public static class CountedBag extends GenericBase<Counted> {}

    static Map<String, Element> elements;
    static Map<String, int[]> shells;
    static List<Traced> tracedList;

    private static Type type(String field) {
        try {
            return AnySetterDirectReadTest.class.getDeclaredField(field).getGenericType();
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] payload(String name) throws IOException {
        try (InputStream in = AnySetterDirectReadTest.class.getResourceAsStream("/payloads/" + name)) {
            return in.readAllBytes();
        }
    }

    private static byte[] utf8(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static final String E = "{\"name\":\"n\",\"number\":1}";

    private final JqMapper jackson = JqMapper.builder().profile(MappingProfile.QUARKUS_JACKSON_3).build();
    private final JqMapper jjq = JqMapper.create();

    @BeforeEach
    void reset() {
        DecodeProbe.TREE_PARSES.set(0);
        DecodeProbe.REFLECTIVE_ARRAY_STORES.set(0);
        constructed = 0;
    }

    private Traced traced(JqMapper mapper, String json) {
        return mapper.fromJsonStrict(utf8(json), Traced.class);
    }

    @Test
    void realPayloadTablesBindFromABorrowedSliceWithOneCallPerEntryAndNoTree() throws IOException {
        byte[] elementDoc = payload("element.json");
        byte[] shellsDoc = payload("shells.json");
        Map<String, Element> expected = jackson.fromJsonStrict(elementDoc, type("elements"));
        Map<String, int[]> expectedShells = jackson.fromJsonStrict(shellsDoc, type("shells"));
        byte[] elementArray = Arrays.copyOf(elementDoc, elementDoc.length + 3);
        byte[] shellsArray = Arrays.copyOf(shellsDoc, shellsDoc.length + 3);
        DecodeProbe.TREE_PARSES.set(0);

        ElementTable table = jackson.fromJsonStrict(elementArray, 0, elementDoc.length, ElementTable.class);
        ShellsTable shellTable = jackson.fromJsonStrict(shellsArray, 0, shellsDoc.length, ShellsTable.class);
        Arrays.fill(elementArray, (byte) 'X');
        Arrays.fill(shellsArray, (byte) 'X');

        assertEquals(0, DecodeProbe.TREE_PARSES.get());
        assertEquals(0, DecodeProbe.REFLECTIVE_ARRAY_STORES.get());
        assertEquals(119, table.puts());
        assertEquals(119, shellTable.puts());
        assertEquals(expected, table.entries());
        assertEquals(List.copyOf(expected.keySet()), List.copyOf(table.entries().keySet()));
        for (var entry : expectedShells.entrySet()) {
            assertArrayEquals(entry.getValue(), shellTable.entries().get(entry.getKey()));
        }
        assertEquals(JqValues.parseStrict(elementDoc), JqValues.parseStrict(jackson.toJsonBytes(table)));
        assertEquals(JqValues.parseStrict(shellsDoc), JqValues.parseStrict(jackson.toJsonBytes(shellTable)));
    }

    @Test
    void membersAreBoundInDocumentOrderAndOnlyUnclaimedKeysReachTheHandler() {
        Traced bound = traced(jackson, "{\"a\":" + E + ",\"known\":2,\"hidden\":9,\"\\u0062\":null,\"alt\":3}");
        assertEquals(List.of("a=Counted[name=n, number=1]", "known=2", "b=null", "known=3"), bound.trace);
        assertEquals(7, bound.hidden);
        assertEquals(1, constructed);
        assertEquals(0, DecodeProbe.TREE_PARSES.get());
    }

    @Test
    void repeatedKeysAreDeliveredUnderTheJacksonProfileAndRejectedNatively() {
        String json = "{\"a\":" + E + ",\"a\":null}";
        assertEquals(List.of("a=Counted[name=n, number=1]", "a=null"), traced(jackson, json).trace);
        IllegalArgumentException tree = assertThrows(IllegalArgumentException.class,
                () -> JqValues.parseStrict(utf8(json)));
        IllegalArgumentException direct = assertThrows(IllegalArgumentException.class, () -> traced(jjq, json));
        assertEquals(tree.getMessage(), direct.getMessage());
        assertEquals(2, constructed);
    }

    @Test
    void aNoncanonicalValueIsConvertedOnItsOwnAndConstructedOnce() {
        Traced bound = traced(jackson, "{\"a\":" + E + ",\"b\":{\"name\":\"m\",\"number\":\"5\"}}");
        assertEquals(List.of("a=Counted[name=n, number=1]", "b=Counted[name=m, number=5]"), bound.trace);
        assertEquals(2, constructed);
        assertEquals(1, DecodeProbe.TREE_PARSES.get());
    }

    @Test
    void aThrowingHandlerEndsTheReadWithItsCauseAndKey() {
        JqMapperException failure = assertThrows(JqMapperException.class,
                () -> traced(jackson, "{\"a\":" + E + ",\"boom\":" + E + ",\"c\":" + E + "}"));
        assertEquals("handler", failure.getCause().getMessage());
        assertTrue(failure.getMessage().contains("boom"), failure.getMessage());
        assertEquals(2, constructed);
    }

    @Test
    void aThrowingValueConstructorEndsTheReadWithoutASecondConstruction() {
        JqMapperException failure = assertThrows(JqMapperException.class,
                () -> traced(jackson, "{\"a\":{\"name\":\"n\",\"number\":-1},\"c\":" + E + "}"));
        assertEquals("negative", failure.getCause().getMessage());
        assertTrue(failure.getMessage().contains("$.a"), failure.getMessage());
        assertEquals(1, constructed);
    }

    @Test
    void laterMalformedInputWinsOverAnEarlierHandlerFailureAndNothingRunsTwice() {
        String json = "{\"a\":" + E + ",\"boom\":" + E + ",\"c\":}";
        IllegalArgumentException tree = assertThrows(IllegalArgumentException.class,
                () -> JqValues.parseStrict(utf8(json)));
        IllegalArgumentException direct = assertThrows(IllegalArgumentException.class, () -> traced(jackson, json));
        assertEquals(tree.getMessage(), direct.getMessage());
        assertEquals(2, constructed);
    }

    @Test
    void aTableInsideAListBindsEachElementOnceWhenALaterSiblingFails() {
        String json = "[{\"a\":" + E + "},{\"b\":{\"name\":\"n\",\"number\":-1}}]";
        assertThrows(JqMapperException.class, () -> jackson.fromJsonStrict(utf8(json), type("tracedList")));
        assertEquals(2, constructed);
    }

    @Test
    void treeValuesHandedToAHandlerDoNotReferenceBorrowedInput() {
        byte[] doc = utf8("{\"s\":{\"t\":\"text\",\"long\":\"" + "y".repeat(200) + "\",\"esc\":\"a\\nb\u00e9\",\"num\":[1.50,12345678901234567890.25,1e3]}}");
        byte[] array = Arrays.copyOf(doc, doc.length);
        Raw bound = jackson.fromJsonStrict(array, 0, array.length, Raw.class);
        Arrays.fill(array, (byte) 'X');
        io.hyperfoil.tools.jjq.value.JqObject tree = (io.hyperfoil.tools.jjq.value.JqObject) bound.seen.get("s");
        assertEquals("text", tree.get("t").stringValue());
        assertEquals("y".repeat(200), tree.get("long").stringValue());
        assertEquals("a\nb\u00e9", tree.get("esc").stringValue());
        assertEquals("[1.5,12345678901234567890.25,1000]", tree.get("num").toJsonString());
    }

    @Test
    void aHandlerDeclaredOnAGenericSuperclassReceivesTheBoundType() {
        CountedBag bag = jackson.fromJsonStrict(utf8("{\"a\":" + E + "}"), CountedBag.class);
        assertEquals(List.of(new Counted("n", 1)), bag.values);
    }

    @Test
    void nullInsideAPrimitiveArrayValueFollowsTheProfile() {
        byte[] doc = utf8("{\"He\":[2,null]}");
        assertArrayEquals(new int[] {2, 0}, jjq.fromJsonStrict(doc, ShellsTable.class).entries().get("He"));
        JqMapperException failure = assertThrows(JqMapperException.class,
                () -> jackson.fromJsonStrict(doc, ShellsTable.class));
        assertTrue(failure.getMessage().contains("He"), failure.getMessage());
    }

    @Test
    void anySetterTypesStayOutOfReplayablePlans() {
        DirectReader<ElementTable> reader = new DirectReader<>() {
            @Override
            public Class<ElementTable> type() {
                return ElementTable.class;
            }

            @Override
            public ElementTable read(byte[] json, JqMapper mapper) {
                throw DirectReadFallbackException.INSTANCE;
            }
        };
        JqMapper registered = JqMapper.builder().registerDirectReader(reader).build();
        assertTrue(registered.bindingSchemaFor(ElementTable.class).eligibleForDirectReader());
        assertNull(RootMapRead.create(new TypeToken<Map<String, ElementTable>>() {}.getType(), registered));
        assertFalse(((ClassMapping<Traced>) jackson.getMapping(Traced.class)).supportsDirectRead());
    }
}
