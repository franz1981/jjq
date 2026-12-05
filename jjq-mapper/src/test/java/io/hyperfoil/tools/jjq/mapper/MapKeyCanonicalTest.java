package io.hyperfoil.tools.jjq.mapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MapKeyCanonicalTest {

    record Holder(Map<String, Integer> m) {}

    static final Type MAP = new TypeToken<Map<String, Integer>>() {}.getType();
    static final JqMapper MAPPER = JqMapper.create();

    private static byte[] utf8(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static String firstKey(Map<String, Integer> map) {
        return map.keySet().iterator().next();
    }

    @ParameterizedTest
    @ValueSource(strings = {"k", "k0000001", "a-key-longer-than-two-words", "esc\\u0061ped"})
    void mapKeysAreCanonical(String key) {
        byte[] root = utf8("{\"" + key + "\":1,\"other\":2}");
        byte[] field = utf8("{\"m\":{\"" + key + "\":1,\"other\":2}}");
        Map<String, Integer> first = MAPPER.fromJsonStrict(root, MAP);
        assertEquals(key.replace("\\u0061", "a"), firstKey(first));
        assertSame(firstKey(first), firstKey(MAPPER.fromJsonStrict(root, MAP)));
        assertSame(firstKey(MAPPER.fromJsonStrict(field, Holder.class).m()),
                firstKey(MAPPER.fromJsonStrict(field, Holder.class).m()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"k", "{\"k\\", "{\"long-key-without-an-end", "{k\":1}", "{\"a\":1 \"b\":2}"})
    void malformedKeysFailLikeTheTreeParser(String json) {
        IllegalArgumentException tree = assertThrows(IllegalArgumentException.class,
                () -> io.hyperfoil.tools.jjq.value.JqValues.parseStrict(utf8(json)));
        IllegalArgumentException direct = assertThrows(IllegalArgumentException.class,
                () -> MAPPER.fromJsonStrict(utf8(json), MAP));
        assertEquals(tree.getMessage(), direct.getMessage());
    }
}
