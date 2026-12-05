package io.hyperfoil.tools.jjq.mapper;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SerializationSchemaTest {

    @JqOrder({"group", "nope"})
    public record Ordered(String name, @JqInclude(JqInclude.Include.NON_NULL) Integer number,
                          @JqAccess(JqAccess.Access.WRITE_ONLY) String secret, int group) {}

    public static class Bean {
        public int open = 1;
        private int hidden = 2;
        private int viaGetter = 3;

        public int getViaGetter() {
            return viaGetter;
        }

        public void setHidden(int hidden) {
            this.hidden = hidden;
        }
    }

    private static final JqMapper JACKSON = JqMapper.builder().profile(MappingProfile.QUARKUS_JACKSON_3).build();

    @Test
    void serializationFieldsAreTheWrittenPropertiesInOutputOrder() {
        BindingSchema schema = JACKSON.bindingSchemaFor(Ordered.class);
        assertEquals(MappingProfile.QUARKUS_JACKSON_3, schema.profile());
        assertEquals(List.of("group", "name", "number"),
                schema.serializationFields().stream().map(BindingSchema.WriteProperty::wireName).toList());
        assertTrue(schema.eligibleForDirectWriter(), schema.directWriterIneligibilityReasons().toString());
        BindingSchema.WriteProperty number = schema.serializationFields().get(2);
        assertEquals("number", number.accessor().getName());
        assertEquals(Integer.class, number.javaType());
        assertEquals(JqInclude.Include.NON_NULL, number.inclusion());
        assertThrows(UnsupportedOperationException.class, () -> schema.serializationFields().clear());
    }

    @Test
    void unknownOrderNameFailsOnlyUnderTheNativeProfile() {
        assertThrows(JqMapperException.class, () -> JqMapper.create().bindingSchemaFor(Ordered.class));
    }

    @Test
    void readMemberMirrorsTheMapperAndPrivateMembersBlockTheWriter() {
        BindingSchema schema = JqMapper.create().bindingSchemaFor(Bean.class);
        BindingSchema.WriteProperty open = schema.serializationFields().stream()
                .filter(p -> p.wireName().equals("open")).findFirst().orElseThrow();
        BindingSchema.WriteProperty viaGetter = schema.serializationFields().stream()
                .filter(p -> p.wireName().equals("viaGetter")).findFirst().orElseThrow();
        assertEquals("open", open.field().getName());
        assertNull(open.accessor());
        assertEquals("getViaGetter", viaGetter.accessor().getName());
        assertFalse(schema.eligibleForDirectWriter());
        assertEquals(List.of("field 'hidden' has no package-visible accessor or field"),
                schema.directWriterIneligibilityReasons());
    }

    public static class InheritsProtected extends io.hyperfoil.tools.jjq.mapper.otherpkg.ProtectedBase {
        public int own = 1;
    }

    @Test
    void protectedMemberOfASuperclassInAnotherPackageBlocksTheWriter() {
        BindingSchema schema = JqMapper.create().bindingSchemaFor(InheritsProtected.class);
        assertEquals(2, schema.serializationFields().size());
        assertEquals(List.of("field 'inherited' has no package-visible accessor or field"),
                schema.directWriterIneligibilityReasons());
    }
}
