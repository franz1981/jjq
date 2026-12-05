package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.value.JqObject;
import io.hyperfoil.tools.jjq.value.JqValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SliceReadTest {

    public record Element(String name, int number, int group) {}

    public record Holder(JqValue raw) {}

    static Map<String, Element> elements;
    static Map<String, int[]> shells;
    static Map<String, JqValue> trees;
    static List<Element> list;

    private static final int PAD = 5;

    private static Type type(String field) {
        try {
            return SliceReadTest.class.getDeclaredField(field).getGenericType();
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] payload(String name) throws IOException {
        try (InputStream in = SliceReadTest.class.getResourceAsStream("/payloads/" + name)) {
            return in.readAllBytes();
        }
    }

    /** The document surrounded by bytes that are neither valid UTF-8 nor JSON. */
    private static byte[] padded(byte[] doc) {
        byte[] all = new byte[doc.length + 2 * PAD];
        Arrays.fill(all, (byte) 0xFF);
        System.arraycopy(doc, 0, all, PAD, doc.length);
        return all;
    }

    private static byte[] utf8(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private final JqMapper mapper = JqMapper.create();

    @BeforeEach
    void reset() {
        assertTrue(DecodeProbe.ENABLED, "run with -Djjq.mapper.probe=true");
        DecodeProbe.TREE_PARSES.set(0);
        DecodeProbe.REFLECTIVE_ARRAY_STORES.set(0);
    }

    @Test
    void realPayloadsDecodeFromASliceWithoutTreeAndWithoutReflectiveStores() throws IOException {
        byte[] elementDoc = payload("element.json");
        byte[] shellsDoc = payload("shells.json");
        Map<String, Element> expected = mapper.fromJsonStrict(elementDoc, type("elements"));
        Map<String, int[]> expectedShells = mapper.fromJsonStrict(shellsDoc, type("shells"));

        byte[] elementArray = padded(elementDoc);
        byte[] shellsArray = padded(shellsDoc);
        Map<String, Element> table = mapper.fromJsonStrict(elementArray, PAD, elementDoc.length, type("elements"));
        Map<String, int[]> shellTable = mapper.fromJsonStrict(shellsArray, PAD, shellsDoc.length, type("shells"));
        Arrays.fill(elementArray, (byte) 'X');
        Arrays.fill(shellsArray, (byte) 'X');

        assertEquals(0, DecodeProbe.TREE_PARSES.get());
        assertEquals(0, DecodeProbe.REFLECTIVE_ARRAY_STORES.get());
        assertEquals(expected, table);
        assertEquals(List.copyOf(expected.keySet()), List.copyOf(table.keySet()));
        assertEquals(expectedShells.keySet(), shellTable.keySet());
        for (var entry : expectedShells.entrySet()) {
            assertArrayEquals(entry.getValue(), shellTable.get(entry.getKey()));
        }
    }

    @Test
    void classTargetDecodesFromASliceWithoutTree() {
        byte[] one = utf8("{\"name\":\"Helium\",\"number\":2,\"group\":18}");
        assertEquals(new Element("Helium", 2, 18),
                mapper.fromJsonStrict(padded(one), PAD, one.length, Element.class));
        assertEquals(0, DecodeProbe.TREE_PARSES.get());
    }

    @Test
    void listTargetDecodesFromASliceThroughItsElementReader() {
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
            public Object readAt(io.hyperfoil.tools.jjq.value.JqValues.JqCursor cursor, JqMapper m) {
                if (!cursor.beginObject() || cursor.nextField()) throw DirectReadFallbackException.INSTANCE;
                return new Element("stub", 0, 0);
            }
        };
        JqMapper registered = JqMapper.builder().registerDirectReader(reader).build();
        byte[] many = utf8("[{},{}]");
        List<Element> decoded = registered.fromJsonStrict(padded(many), PAD, many.length, type("list"));
        assertEquals(2, decoded.size());
        assertEquals(0, DecodeProbe.TREE_PARSES.get());
    }

    @Test
    void treeValuesBoundFromABorrowedSliceSurviveItsReuse() {
        byte[] doc = utf8("{\"raw\":{\"s\":\"kept\"}}");
        byte[] array = padded(doc);
        Holder holder = mapper.fromJsonStrict(array, PAD, doc.length, Holder.class);
        Map<String, JqValue> map = mapper.fromJsonStrict(array, PAD, doc.length, type("trees"));
        Arrays.fill(array, (byte) 'X');
        assertEquals("kept", ((JqObject) holder.raw()).get("s").stringValue());
        assertEquals("kept", ((JqObject) map.get("raw")).get("s").stringValue());
    }

    @Test
    void wholeArrayReadersReceiveACopyOfTheSlice() {
        byte[][] seen = new byte[1][];
        DirectReader<Element> reader = new DirectReader<>() {
            @Override
            public Class<Element> type() {
                return Element.class;
            }

            @Override
            public Element read(byte[] json, JqMapper m) {
                seen[0] = json;
                return new Element("stub", 0, 0);
            }
        };
        byte[] doc = utf8("{}");
        byte[] array = padded(doc);
        JqMapper registered = JqMapper.builder().registerDirectReader(reader).build();
        registered.fromJsonStrict(array, PAD, doc.length, Element.class);
        assertArrayEquals(doc, seen[0]);
        registered.fromJsonStrict(doc, 0, doc.length, Element.class);
        assertNotSame(doc, seen[0]);
        assertArrayEquals(doc, seen[0]);
        registered.fromJsonStrict(doc, Element.class);
        assertSame(doc, seen[0]);
    }

    @Test
    void regionOutsideTheArrayIsRejected() {
        byte[] doc = utf8("{}{}");
        assertThrows(IndexOutOfBoundsException.class,
                () -> mapper.fromJsonStrict(doc, 2, Integer.MAX_VALUE, type("trees")));
        assertThrows(IndexOutOfBoundsException.class,
                () -> mapper.fromJsonStrict(doc, 2, Integer.MAX_VALUE, Holder.class));
    }
}
