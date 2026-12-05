package io.hyperfoil.tools.jjq.value;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class JqCursorSliceTest {

    private static final byte[][] KEY_A = {{'a'}};

    /** {@code doc} between {@code before} and {@code after}; the slice is {@code [before.length, +doc.length)}. */
    private static byte[] embed(byte[] before, String doc, byte[] after) {
        byte[] d = doc.getBytes(StandardCharsets.UTF_8);
        byte[] all = new byte[before.length + d.length + after.length];
        System.arraycopy(before, 0, all, 0, before.length);
        System.arraycopy(d, 0, all, before.length, d.length);
        System.arraycopy(after, 0, all, before.length + d.length, after.length);
        return all;
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static JqValues.JqCursor atValueOfA(byte[] all, int offset, int length) {
        JqValues.JqCursor c = JqValues.strictCursor(all, offset, length);
        assertTrue(c.beginDocument());
        assertTrue(c.beginObject());
        assertTrue(c.nextField());
        assertEquals(0, c.fieldIndex(KEY_A));
        assertTrue(c.expectColon());
        return c;
    }

    @Test
    void invalidUtf8OutsideTheSliceIsNotValidated() {
        byte[] bad = {(byte) 0xFF};
        String doc = "{\"a\":7}";
        JqValues.JqCursor c = atValueOfA(embed(bad, doc, bad), 1, doc.length());
        assertTrue(c.readInt());
        assertEquals(7, c.intValue());
        assertFalse(c.nextField());
        assertTrue(c.endInput());
    }

    @Test
    void invalidUtf8InsideTheSliceReportsASliceRelativePosition() {
        byte[] all = embed(ascii("\n\n\n"), "{\"a\":\"\u0001\"}", new byte[0]);
        all[3 + 6] = (byte) 0xFF;
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> JqValues.strictCursor(all, 3, all.length - 3));
        assertEquals("Invalid UTF-8 at line 1, column 7", e.getMessage());
    }

    @Test
    void rejectedBomReportsASliceRelativePosition() {
        byte[] all = embed(ascii("\n\n"), "﻿{}", new byte[0]);
        JqValues.JqCursor c = JqValues.strictCursor(all, 2, all.length - 2,
                ParseOptions.defaults().withBomPolicy(ParseOptions.BomPolicy.REJECT));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, c::beginDocument);
        assertEquals("Byte-order mark (BOM) rejected at line 1, column 1", e.getMessage());
    }

    @Test
    void typedReadsStopAtTheSliceEnd() {
        byte[] number = embed(new byte[0], "{\"a\":12", ascii("3}"));
        JqValues.JqCursor n = atValueOfA(number, 0, number.length - 2);
        assertTrue(n.readInt());
        assertEquals(12, n.intValue());

        byte[] literal = embed(new byte[0], "{\"a\":tru", ascii("e}"));
        assertFalse(atValueOfA(literal, 0, literal.length - 2).readBoolean());

        byte[] string = embed(new byte[0], "{\"a\":\"x", ascii("\"}"));
        assertNull(atValueOfA(string, 0, string.length - 2).readString());
    }

    @Test
    void regionOutsideTheArrayIsRejectedWithoutOverflow() {
        byte[] all = ascii("{}{}");
        assertThrows(IndexOutOfBoundsException.class, () -> JqValues.strictCursor(all, 2, Integer.MAX_VALUE));
    }

    @Test
    void trailingContentErrorQuotesOnlyTheSlice() {
        String doc = "{} x";
        byte[] all = embed(ascii("SECRET"), doc, ascii("SECRET"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> JqValues.parseStrict(all, 6, doc.length(), ParseOptions.defaults()));
        IllegalArgumentException whole = assertThrows(IllegalArgumentException.class,
                () -> JqValues.parseStrict(ascii(doc)));
        assertEquals(whole.getMessage(), e.getMessage());
    }
}
