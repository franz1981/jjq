package io.hyperfoil.tools.jjq.mapper.jackson;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqMapperException;
import io.hyperfoil.tools.jjq.mapper.MappingProfile;
import io.hyperfoil.tools.jjq.value.JqValues;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Any-setter and any-getter selection and binding, with jackson-databind 3 as the oracle. */
class JacksonAnyMemberParityTest {

    public record Item(String name, int number) {}

    public abstract static class Traced {
        public final List<String> trace = new ArrayList<>();

        @Override
        public String toString() {
            return trace.toString();
        }
    }

    public static class TypedMethod extends Traced {
        @JsonAnySetter
        public void put(String key, Item value) {
            trace.add(key + "=" + value);
        }
    }

    public static class ArrayMethod extends Traced {
        @JsonAnySetter
        public void put(String key, int[] value) {
            trace.add(key + "=" + Arrays.toString(value));
        }
    }

    public static class GenericBase<V> extends Traced {
        @JsonAnySetter
        public void put(String key, V value) {
            trace.add(key + "=" + value + (value == null ? "" : ":" + value.getClass().getSimpleName()));
        }
    }

    public static class ItemBag extends GenericBase<Item> {}

    public static class ObjectKeyReturning extends Traced {
        @JsonAnySetter
        public Object put(Object key, Item value) {
            trace.add(key + "=" + value);
            return this;
        }
    }

    public static class Overrides extends TypedMethod {
        @Override
        public void put(String key, Item value) {
            trace.add("override " + key);
        }
    }

    public static class DisablesInherited extends TypedMethod {
        @Override
        @JsonAnySetter(enabled = false)
        public void put(String key, Item value) {
            trace.add("disabled " + key);
        }
    }

    public static class TwoMethods extends Traced {
        @JsonAnySetter
        public void first(String key, Item value) {
            trace.add("first");
        }

        @JsonAnySetter
        public void second(String key, Item value) {
            trace.add("second");
        }
    }

    public static class MethodAndField extends Traced {
        @JsonAnySetter
        public Map<String, Item> extras = new LinkedHashMap<>();

        @JsonAnySetter
        public void put(String key, Item value) {
            trace.add("method " + key);
        }

        @Override
        public String toString() {
            return trace + " " + extras;
        }
    }

    @JsonIgnoreProperties({"skip"})
    public static class Claims extends Traced {
        @JsonProperty("known")
        @JsonAlias("alt")
        private int known;

        public void setKnown(int known) {
            trace.add("known=" + known);
        }

        @JsonAnySetter
        public void put(String key, Item value) {
            trace.add(key + "=" + value);
        }
    }

    public static class InitializedField {
        @JsonAnySetter
        public Map<String, Item> extras = new TreeMap<>();

        @Override
        public String toString() {
            return extras.getClass().getSimpleName() + extras;
        }
    }

    public static class NullField {
        @JsonAnySetter
        public Map<String, Item> extras;

        @Override
        public String toString() {
            return extras == null ? "null" : extras.getClass().getSimpleName() + extras;
        }
    }

    public static class UnconstructibleField {
        @JsonAnySetter
        public AbstractMap<String, Item> extras;

        @Override
        public String toString() {
            return String.valueOf(extras);
        }
    }

    public record CreatorParameter(int known, @JsonAnySetter Map<String, Object> extras) {}

    public static class GetterMethod {
        public int known = 1;
        private final Map<String, Object> extras = new LinkedHashMap<>();

        GetterMethod with(String key, Object value) {
            extras.put(key, value);
            return this;
        }

        @JsonAnyGetter
        public Map<String, Object> getExtras() {
            return extras;
        }
    }

    public static class GetterField {
        public int known = 1;
        @JsonAnyGetter
        public Map<String, Item> extras = new LinkedHashMap<>(Map.of("e\"x", new Item("n", 2)));
    }

    public static class NullGetter {
        public int known = 1;

        @JsonAnyGetter
        public Map<String, Object> extras() {
            return null;
        }
    }

    public static class DisabledGetter {
        public int known = 1;

        @JsonAnyGetter(enabled = false)
        public Map<String, Object> extras() {
            return Map.of("x", 1);
        }
    }

    private static final String ITEM = "{\"name\":\"n\",\"number\":1}";

    private final JqMapper jjq = JqMapper.builder().bridge(new JacksonAnnotationBridge())
            .profile(MappingProfile.QUARKUS_JACKSON_3).build();
    private final JsonMapper jackson = JsonMapper.builder().build();

    static Stream<Arguments> reads() {
        return Stream.of(
                Arguments.of(TypedMethod.class, "{\"a\":" + ITEM + ",\"b\":null}"),
                Arguments.of(ArrayMethod.class, "{\"a\":[1,2],\"b\":[]}"),
                Arguments.of(ArrayMethod.class, "{\"a\":[1,null]}"),
                Arguments.of(ItemBag.class, "{\"a\":" + ITEM + "}"),
                Arguments.of(ObjectKeyReturning.class, "{\"a\":" + ITEM + "}"),
                Arguments.of(Overrides.class, "{\"a\":" + ITEM + "}"),
                Arguments.of(DisablesInherited.class, "{\"a\":" + ITEM + "}"),
                Arguments.of(TwoMethods.class, "{\"a\":" + ITEM + "}"),
                Arguments.of(MethodAndField.class, "{\"a\":" + ITEM + "}"),
                Arguments.of(Claims.class, "{\"x\":" + ITEM + ",\"known\":1,\"skip\":" + ITEM + ",\"alt\":2,\"e\\u0078\":null}"),
                Arguments.of(InitializedField.class, "{\"b\":" + ITEM + ",\"a\":null}"),
                Arguments.of(NullField.class, "{\"b\":" + ITEM + ",\"a\":null}"),
                Arguments.of(NullField.class, "{}"),
                Arguments.of(UnconstructibleField.class, "{\"a\":" + ITEM + "}"),
                Arguments.of(UnconstructibleField.class, "{}"));
    }

    private static String outcome(java.util.concurrent.Callable<Object> read) {
        try {
            return String.valueOf(read.call());
        } catch (Exception e) {
            return "fails";
        }
    }

    @ParameterizedTest
    @MethodSource("reads")
    void readsBindLikeJackson(Class<?> type, String json) {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        String expected = outcome(() -> jackson.readValue(bytes, type));
        assertEquals(expected, outcome(() -> jjq.fromJsonStrict(bytes, type)), "direct");
        assertEquals(expected, outcome(() -> jjq.fromJqValue(JqValues.parseStrict(bytes), type)), "tree");
    }

    @Test
    void repeatedKeysAreDeliveredOncePerOccurrenceLikeJackson() throws Exception {
        byte[] bytes = ("{\"x\":" + ITEM + ",\"x\":null,\"known\":1,\"known\":2}").getBytes(StandardCharsets.UTF_8);
        assertEquals(jackson.readValue(bytes, Claims.class).toString(),
                jjq.fromJsonStrict(bytes, Claims.class).toString());
    }

    @Test
    void aCreatorParameterAnySetterIsReportedAsUnsupported() throws Exception {
        byte[] bytes = "{\"known\":1,\"x\":2}".getBytes(StandardCharsets.UTF_8);
        assertEquals("{x=2}", jackson.readValue(bytes, CreatorParameter.class).extras().toString());
        JqMapperException failure = assertThrows(JqMapperException.class,
                () -> jjq.fromJsonStrict(bytes, CreatorParameter.class));
        assertTrue(failure.getMessage().contains("not supported"), failure.getMessage());
    }

    static Stream<Object> writes() {
        return Stream.of(new GetterMethod().with("e\"x", new Item("n", 2)).with("nil", null),
                new GetterField(), new NullGetter(), new DisabledGetter(), new GetterMethod());
    }

    @ParameterizedTest
    @MethodSource("writes")
    void writesEmitTheTokensJacksonEmits(Object value) {
        assertEquals(jackson.writeValueAsString(value), new String(jjq.toJsonBytes(value), StandardCharsets.UTF_8));
    }

    @Test
    void aCollidingAnyGetterKeyIsWrittenOnceWhereJacksonWritesItTwice() {
        Object value = new GetterMethod().with("known", 2);
        assertEquals("{\"known\":1,\"known\":2}", jackson.writeValueAsString(value));
        assertEquals("{\"known\":2}", new String(jjq.toJsonBytes(value), StandardCharsets.UTF_8));
    }
}
