package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DirectWriterTest {

    record Element(String name, int number) {}

    static final class ElementWriter implements DirectWriter<Element> {
        @Override
        public Class<Element> type() {
            return Element.class;
        }

        @Override
        public void write(Element value, BytOutput out, JqMapper mapper) {
            out.writeAsciiString("\"W:" + value.name() + "\"");
        }
    }

    private static final JqMapper MAPPER = JqMapper.builder().registerDirectWriter(new ElementWriter()).build();
    private static final Element H = new Element("H", 1);

    private interface Append {
        void to(BytOutput out);
    }

    private static String bytes(Append append) {
        BytOutput out = JqValues.acquireByteBuffer();
        append.to(out);
        return new String(JqValues.releaseByteBuffer(out), StandardCharsets.UTF_8);
    }

    @Test
    void unannotatedRootRecordUsesWriter() {
        assertEquals("\"W:H\"", new String(MAPPER.toJsonBytes(H), StandardCharsets.UTF_8));
    }

    @Test
    void randomAccessListElementsUseWriter() {
        assertEquals("[\"W:H\",null]", bytes(out -> MAPPER.appendJsonArrayBytes(java.util.Arrays.asList(H, null), out)));
    }

    @Test
    void iteratedCollectionElementsUseWriter() {
        assertEquals("[\"W:H\"]", bytes(out -> MAPPER.appendJsonArrayBytes(new ArrayDeque<>(List.of(H)), out)));
    }

    @Test
    void mapValuesUseWriter() {
        assertEquals("{\"k\":\"W:H\"}", bytes(out -> MAPPER.appendJsonMapBytes(Map.of("k", H), out)));
    }

    @Test
    void objectArrayElementsUseWriter() {
        assertEquals("[\"W:H\"]", bytes(out -> MAPPER.appendJsonArrayBytes(new Object[] {H}, out)));
    }

    @Test
    void duplicateRegistrationFailsFast() {
        assertThrows(JqMapperException.class, () -> JqMapper.builder()
                .registerDirectWriter(new ElementWriter())
                .registerDirectWriter(new ElementWriter()));
    }

    public record Failing(String name) {
        public String name() {
            throw new IllegalStateException("accessor");
        }
    }

    @Test
    void failedSerializationReturnsItsBufferToThePool() {
        var before = io.hyperfoil.tools.jjq.value.JqValues.acquireByteBuffer();
        io.hyperfoil.tools.jjq.value.JqValues.discardByteBuffer(before);
        assertThrows(RuntimeException.class, () -> JqMapper.create().toJsonBytes(new Failing("x")));
        var after = io.hyperfoil.tools.jjq.value.JqValues.acquireByteBuffer();
        io.hyperfoil.tools.jjq.value.JqValues.discardByteBuffer(after);
        assertSame(before, after);
    }
}
