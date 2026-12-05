package io.hyperfoil.tools.jjq.mapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Expected values are the output of jackson-databind 3.1.8 with its default {@code JsonMapper}. */
class JacksonProfileTest {

    public record Plain(int zeta, String alpha, int mid) {}

    public record Boxed(Integer n, String s) {}

    public record Wide(long v) {}

    public static class Bean {
        public int zeta = 7;
        public String alpha;
        public int mid = 9;
    }

    static Map<String, int[]> shells;
    static Map<String, Integer> counts;

    private static Type type(String field) {
        try {
            return JacksonProfileTest.class.getDeclaredField(field).getGenericType();
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] utf8(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private final JqMapper jackson = JqMapper.builder().profile(MappingProfile.QUARKUS_JACKSON_3).build();
    private final JqMapper jjq = JqMapper.create();

    @Test
    void nullForAPrimitivePropertyFails() {
        String json = "{\"zeta\":null,\"alpha\":\"x\",\"mid\":1}";
        assertThrows(JqMapperException.class, () -> jackson.fromJsonStrict(utf8(json), Plain.class));
        assertThrows(JqMapperException.class, () -> jackson.fromJsonStrict(utf8(json), Bean.class));
        assertEquals(new Plain(0, "x", 1), jjq.fromJsonStrict(utf8(json), Plain.class));
    }

    @Test
    void missingPrimitiveFailsForARecordAndKeepsABeanInitializer() {
        String json = "{\"alpha\":\"x\"}";
        assertThrows(JqMapperException.class, () -> jackson.fromJsonStrict(utf8(json), Plain.class));
        DecodeProbe.TREE_PARSES.set(0);
        Bean bean = jackson.fromJsonStrict(utf8(json), Bean.class);
        assertEquals(0, DecodeProbe.TREE_PARSES.get());
        assertEquals(7, bean.zeta);
        assertEquals(9, bean.mid);
        assertEquals(new Plain(0, "x", 0), jjq.fromJsonStrict(utf8(json), Plain.class));
    }

    @Test
    void nullAndMissingBoxedPropertiesBindNull() {
        assertEquals(new Boxed(null, null), jackson.fromJsonStrict(utf8("{\"n\":null}"), Boxed.class));
    }

    @Test
    void nullInsideAPrimitiveArrayFails() {
        assertThrows(JqMapperException.class, () -> jackson.fromJsonStrict(utf8("[1,null,3]"), (Type) int[].class));
        JqMapperException inMap = assertThrows(JqMapperException.class,
                () -> jackson.fromJsonStrict(utf8("{\"He\":[2,null]}"), type("shells")));
        assertTrue(inMap.getMessage().contains("He"), inMap.getMessage());
        Map<String, int[]> nativeMap = jjq.fromJsonStrict(utf8("{\"He\":[2,null]}"), type("shells"));
        assertArrayEquals(new int[] {2, 0}, nativeMap.get("He"));
        Map<String, int[]> nullArray = jackson.fromJsonStrict(utf8("{\"He\":null}"), type("shells"));
        assertTrue(nullArray.containsKey("He"));
        assertNull(nullArray.get("He"));
    }

    @ParameterizedTest
    @CsvSource({"1.9,1", "1.0,1", "-1.9,-1", "1e2,100", "\"5\",5", "\" 5 \",5"})
    void numbersWithAFractionTruncateIntoIntegralTargets(String literal, int expected) {
        String json = "{\"zeta\":" + literal + ",\"alpha\":\"x\",\"mid\":1}";
        assertEquals(expected, jackson.fromJsonStrict(utf8(json), Plain.class).zeta());
        assertEquals(expected, jackson.fromJsonStrict(utf8("{\"n\":" + literal + "}"), Boxed.class).n());
        assertEquals(expected, jackson.fromJsonStrict(utf8("{\"v\":" + literal + "}"), Wide.class).v());
        assertEquals(expected, ((int[]) jackson.fromJsonStrict(utf8("[" + literal + "]"), (Type) int[].class))[0]);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"1.5\"", "true", "2147483648", "2147483648.5", "1e30", "\"\""})
    void valuesJacksonRejectsForAnIntStillFail(String literal) {
        String json = "{\"zeta\":" + literal + ",\"alpha\":\"x\",\"mid\":1}";
        assertThrows(JqMapperException.class, () -> jackson.fromJsonStrict(utf8(json), Plain.class));
    }

    @Test
    void fractionsStayRejectedUnderTheNativeProfile() {
        assertThrows(JqMapperException.class,
                () -> jjq.fromJsonStrict(utf8("{\"zeta\":1.9,\"alpha\":\"x\",\"mid\":1}"), Plain.class));
    }

    @Test
    void duplicateKeysKeepTheLastValue() {
        Map<String, Integer> map = jackson.fromJsonStrict(utf8("{\"a\":1,\"b\":5,\"a\":2}"), type("counts"));
        assertEquals(List.of("a", "b"), List.copyOf(map.keySet()));
        assertEquals(Map.of("a", 2, "b", 5), map);
        assertEquals(Map.of("a", 2), jackson.fromJsonStrict(utf8("{\"a\":null,\"a\":2}"), type("counts")));
        assertEquals(new Plain(5, "x", 1), jackson.fromJsonStrict(
                utf8("{\"zeta\":1,\"alpha\":\"x\",\"mid\":1,\"zeta\":5}"), Plain.class));
        assertThrows(IllegalArgumentException.class,
                () -> jjq.fromJsonStrict(utf8("{\"a\":1,\"b\":5,\"a\":2}"), type("counts")));
    }

    @Test
    void anInvalidEarlierDuplicateStillFails() {
        assertThrows(JqMapperException.class,
                () -> jackson.fromJsonStrict(utf8("{\"a\":[1,\"x\"],\"a\":[2]}"), type("shells")));
    }
}
