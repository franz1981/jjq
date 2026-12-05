package io.hyperfoil.tools.jjq.quarkus.deployment;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.hyperfoil.tools.jjq.mapper.BindingSchema;
import io.hyperfoil.tools.jjq.mapper.DirectReadFallbackException;
import io.hyperfoil.tools.jjq.mapper.DirectReader;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqMapperException;
import io.hyperfoil.tools.jjq.mapper.MappingProfile;
import io.hyperfoil.tools.jjq.mapper.TypeConverter;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqDirectReads;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.hyperfoil.tools.jjq.value.ParseOptions;
import io.quarkus.gizmo2.ClassOutput;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.Gizmo;
import io.quarkus.gizmo2.LocalVar;
import io.quarkus.gizmo2.creator.BlockCreator;
import io.quarkus.gizmo2.desc.ClassMethodDesc;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.gizmo2.desc.FieldDesc;
import io.quarkus.gizmo2.desc.InterfaceMethodDesc;
import io.quarkus.gizmo2.desc.MethodDesc;

/**
 * Generates the reader of a no-arg class whose only binding is an
 * any-setter: the instance is constructed first, then every member is
 * decoded as the any-setter's value type and handed over in the
 * document's order. A value off the canonical path is converted by the
 * mapper on its own; after construction the read returns or throws.
 */
final class JjqAnySetterReaders {

    private static final Class<?> CURSOR = JqValues.JqCursor.class;
    private static final MethodDesc M_CURSOR = MethodDesc.of(JqValues.class, "strictCursor", CURSOR,
            byte[].class, int.class, int.class, ParseOptions.class);
    private static final MethodDesc M_BEGIN_DOCUMENT = MethodDesc.of(CURSOR, "beginDocument", boolean.class);
    private static final MethodDesc M_BEGIN_OBJECT = MethodDesc.of(CURSOR, "beginObject", boolean.class);
    private static final MethodDesc M_NEXT_FIELD = MethodDesc.of(CURSOR, "nextField", boolean.class);
    private static final MethodDesc M_KEY = MethodDesc.of(CURSOR, "readObjectKey", String.class);
    private static final MethodDesc M_COLON = MethodDesc.of(CURSOR, "expectColon", boolean.class);
    private static final MethodDesc M_END_INPUT = MethodDesc.of(CURSOR, "endInput", boolean.class);
    private static final MethodDesc M_PEEK = MethodDesc.of(CURSOR, "peekValue", JqValues.JqCursor.ValueKind.class);
    private static final MethodDesc M_READ_NULL = MethodDesc.of(CURSOR, "readNull", boolean.class);
    private static final MethodDesc M_READ_STRING = MethodDesc.of(CURSOR, "readString", String.class);
    private static final MethodDesc M_READ_INT = MethodDesc.of(CURSOR, "readInt", boolean.class);
    private static final MethodDesc M_INT_VALUE = MethodDesc.of(CURSOR, "intValue", int.class);
    private static final MethodDesc M_READ_LONG = MethodDesc.of(CURSOR, "readLong", boolean.class);
    private static final MethodDesc M_LONG_VALUE = MethodDesc.of(CURSOR, "longValue", long.class);
    private static final MethodDesc M_READ_DOUBLE = MethodDesc.of(CURSOR, "readDouble", boolean.class);
    private static final MethodDesc M_DOUBLE_VALUE = MethodDesc.of(CURSOR, "doubleValue", double.class);
    private static final MethodDesc M_READ_BOOLEAN = MethodDesc.of(CURSOR, "readBoolean", boolean.class);
    private static final MethodDesc M_BOOLEAN_VALUE = MethodDesc.of(CURSOR, "booleanValue", boolean.class);
    private static final MethodDesc M_MARK = MethodDesc.of(CURSOR, "mark", long.class);
    private static final MethodDesc M_RESET = MethodDesc.of(CURSOR, "reset", void.class, long.class);
    private static final MethodDesc M_READ_VALUE = MethodDesc.of(CURSOR, "readValue", JqValue.class);
    private static final MethodDesc M_READ_DETACHED = MethodDesc.of(CURSOR, "readValueDetached", JqValue.class);
    private static final MethodDesc M_FROM_VALUE = MethodDesc.of(JqMapper.class, "fromJqValue", Object.class,
            JqValue.class, Class.class);
    private static final MethodDesc M_CONSTRUCTION_FAILURE = InterfaceMethodDesc.of(
            ClassDesc.of(DirectReader.class.getName()), "constructionFailure",
            MethodTypeDesc.of(ClassDesc.of(JqMapperException.class.getName()),
                    ClassDesc.of(Class.class.getName()), ClassDesc.of(Throwable.class.getName())));
    private static final MethodDesc M_ENTRY_FAILURE = MethodDesc.of(JjqDirectReads.class, "entryFailure",
            RuntimeException.class, Class.class, String.class, Throwable.class);
    private static final MethodDesc M_AFTER_CONSTRUCTION = MethodDesc.of(JjqDirectReads.class, "afterConstruction",
            RuntimeException.class, RuntimeException.class, Class.class, byte[].class, int.class, int.class,
            ParseOptions.class);
    private static final MethodDesc M_EQUALS = MethodDesc.of(String.class, "equals", boolean.class, Object.class);
    private static final MethodDesc M_SET_ADD = MethodDesc.of(HashSet.class, "add", boolean.class, Object.class);
    private static final MethodDesc M_MAP_PUT = InterfaceMethodDesc.of(ClassDesc.of(Map.class.getName()), "put",
            MethodTypeDesc.of(ClassDesc.of(Object.class.getName()), ClassDesc.of(Object.class.getName()),
                    ClassDesc.of(Object.class.getName())));
    private static final FieldDesc FALLBACK = FieldDesc.of(DirectReadFallbackException.class, "INSTANCE");

    private JjqAnySetterReaders() {}

    /** The nested record whose generated reader decodes the any-setter's values, or null. */
    static Class<?> valueHelper(BindingSchema schema) {
        BindingSchema.AnySetter any = schema.anySetter();
        return any != null && any.valueKind() == TypeConverter.Kind.RECORD ? any.valueClass() : null;
    }

    static void generate(ClassOutput output, Class<?> type, BindingSchema schema) {
        BindingSchema.AnySetter any = schema.anySetter();
        Class<?> value = any.valueClass();
        if (!schema.fields().isEmpty()) {
            throw new IllegalArgumentException("jjq: " + type.getName()
                    + " mixes properties " + schema.knownKeys() + " with an any-setter, the mapper binds it");
        }
        boolean nested = any.valueKind() == TypeConverter.Kind.RECORD;
        if (nested ? !leaf(value) : !scalar(value) && !primitiveArray(value)) {
            throw new IllegalArgumentException("jjq: any-setter value " + value.getName() + " of "
                    + type.getName() + " has no generated decode, the mapper binds it");
        }
        boolean jackson = schema.profile() == MappingProfile.QUARKUS_JACKSON_3;
        String readerName = JjqProcessor.directReaderClassNameFor(type.getName());
        ClassDesc self = ClassDesc.of(readerName);
        ClassDesc valueReader = nested
                ? ClassDesc.of(JjqProcessor.directReaderClassNameFor(value.getName())) : null;
        ClassDesc cursorDesc = ClassDesc.of(CURSOR.getName());
        ClassDesc mapperDesc = ClassDesc.of(JqMapper.class.getName());
        ClassDesc valueDesc = ClassDesc.ofDescriptor(value.descriptorString());
        ClassDesc typeDesc = ClassDesc.ofDescriptor(type.descriptorString());

        Gizmo gizmo = Gizmo.create(output).withDebugInfo(false).withParameters(false);
        gizmo.class_(readerName, cc -> {
            cc.implements_(DirectReader.class);
            FieldDesc options = cc.field("options", fc -> fc.setType(ParseOptions.class));
            FieldDesc values = nested ? cc.field("values", fc -> fc.setType(valueReader)) : null;
            cc.constructor(mc -> mc.body(bc -> {
                bc.invokeSpecial(ConstructorDesc.of(Object.class), mc.this_());
                Expr defaults = bc.invokeStatic(MethodDesc.of(ParseOptions.class, "defaults", ParseOptions.class));
                bc.set(mc.this_().field(options), jackson
                        ? bc.invokeVirtual(MethodDesc.of(ParseOptions.class, "withDuplicatePolicy",
                                ParseOptions.class, ParseOptions.DuplicatePolicy.class), defaults,
                                Const.of(ParseOptions.DuplicatePolicy.KEEP_LAST))
                        : defaults);
                if (nested) {
                    bc.set(mc.this_().field(values), bc.new_(ConstructorDesc.of(valueReader)));
                }
                bc.return_();
            }));
            cc.method("type", mc -> {
                mc.returning(Class.class);
                mc.body(bc -> bc.return_(Const.of(type)));
            });

            MethodDesc decode = cc.method("value", MethodTypeDesc.of(valueDesc, cursorDesc, mapperDesc), mc -> {
                var cursor = mc.parameter("cursor", CURSOR);
                var mapper = mc.parameter("mapper", JqMapper.class);
                mc.body(bc -> {
                    LocalVar mark = bc.localVar("mark", bc.invokeVirtual(M_MARK, cursor));
                    bc.try_(tc -> {
                        tc.body(tb -> tb.return_(emitValue(tb, value, nested, jackson, cursor, mapper,
                                nested ? tb.get(mc.this_().field(values)) : null, valueReader)));
                        tc.catch_(DirectReadFallbackException.class, "declined", (cb, declined) -> {
                            cb.ifNull(mapper, t -> t.throw_(declined));
                            cb.invokeVirtual(M_RESET, cursor, mark);
                            Expr converted = cb.invokeVirtual(M_FROM_VALUE, mapper,
                                    cb.invokeVirtual(M_READ_DETACHED, cursor), Const.of(value));
                            cb.return_(value.isPrimitive() ? cb.unbox(cb.cast(converted, boxed(value)))
                                    : cb.cast(converted, value));
                        });
                    });
                });
            });

            MethodDesc bind = cc.method("bind", MethodTypeDesc.of(ClassDesc.ofDescriptor("V"),
                    cursorDesc, typeDesc, mapperDesc), mc -> {
                var cursorParam = mc.parameter("cursor", CURSOR);
                var target = mc.parameter("target", type);
                var mapper = mc.parameter("mapper", JqMapper.class);
                mc.body(bc -> {
                    // A loop may not start at the method's first instruction.
                    LocalVar cursor = bc.localVar("in", cursorParam);
                    LocalVar seen = jackson ? null
                            : bc.localVar("seen", bc.new_(ConstructorDesc.of(HashSet.class)));
                    bc.while_(cond -> cond.yield(cond.invokeVirtual(M_NEXT_FIELD, cursor)), body -> {
                        LocalVar key = body.localVar("key", body.invokeVirtual(M_KEY, cursor));
                        body.ifNull(key, t -> t.throw_(t.getStaticField(FALLBACK)));
                        fallbackUnless(body, body.invokeVirtual(M_COLON, cursor));
                        emitSkipOr(body, schema.skippedNames().iterator(), key, cursor, entry -> {
                            if (seen != null) {
                                fallbackUnless(entry, entry.invokeVirtual(M_SET_ADD, seen, key));
                            }
                            entry.try_(tc -> {
                                tc.body(tb -> emitStore(tb, type, any, target, key,
                                        tb.invokeVirtual(decode, mc.this_(), cursor, mapper)));
                                tc.catch_(Throwable.class, "failure", (cb, failure) -> cb.throw_(
                                        cb.invokeStatic(M_ENTRY_FAILURE, Const.of(type), key, failure)));
                            });
                        });
                    });
                    fallbackUnless(bc, bc.invokeVirtual(M_END_INPUT, cursor));
                    bc.return_();
                });
            });

            MethodDesc slice = ClassMethodDesc.of(self, "read", MethodTypeDesc.of(
                    ClassDesc.of(Object.class.getName()), ClassDesc.ofDescriptor("[B"),
                    ClassDesc.ofDescriptor("I"), ClassDesc.ofDescriptor("I"), mapperDesc));
            cc.method("read", mc -> {
                mc.returning(Object.class);
                var json = mc.parameter("json", byte[].class);
                var mapper = mc.parameter("mapper", JqMapper.class);
                mc.body(bc -> bc.return_(bc.invokeVirtual(slice, mc.this_(), json, Const.of(0),
                        json.length(), mapper)));
            });
            cc.method("read", mc -> {
                mc.returning(Object.class);
                var json = mc.parameter("json", byte[].class);
                var offset = mc.parameter("offset", int.class);
                var length = mc.parameter("length", int.class);
                var mapper = mc.parameter("mapper", JqMapper.class);
                mc.body(bc -> {
                    LocalVar cursor = bc.localVar("cursor", bc.invokeStatic(M_CURSOR,
                            List.of(json, offset, length, bc.get(mc.this_().field(options)))));
                    fallbackUnless(bc, bc.invokeVirtual(M_BEGIN_DOCUMENT, cursor));
                    fallbackUnless(bc, bc.invokeVirtual(M_BEGIN_OBJECT, cursor));
                    LocalVar target = bc.localVar("target", Const.ofNull(type));
                    bc.try_(tc -> {
                        tc.body(tb -> tb.set(target, tb.new_(ConstructorDesc.of(type))));
                        tc.catch_(Throwable.class, "failure", (cb, failure) -> cb.throw_(
                                cb.invokeStatic(M_CONSTRUCTION_FAILURE, Const.of(type), failure)));
                    });
                    bc.try_(tc -> {
                        tc.body(tb -> tb.invokeVirtual(bind, mc.this_(), cursor, target, mapper));
                        tc.catch_(RuntimeException.class, "failure", (cb, failure) -> cb.throw_(
                                cb.invokeStatic(M_AFTER_CONSTRUCTION, List.of(failure, Const.of(type), json,
                                        offset, length, cb.get(mc.this_().field(options))))));
                    });
                    bc.return_(target);
                });
            });
        });
    }

    private static void emitSkipOr(BlockCreator bc, java.util.Iterator<String> skipped, Expr key, Expr cursor,
            java.util.function.Consumer<BlockCreator> entry) {
        if (!skipped.hasNext()) {
            entry.accept(bc);
            return;
        }
        String name = skipped.next();
        bc.ifElse(bc.invokeVirtual(M_EQUALS, key, Const.of(name)),
                t -> t.invokeVirtual(M_READ_VALUE, cursor),
                e -> emitSkipOr(e, skipped, key, cursor, entry));
    }

    private static void emitStore(BlockCreator bc, Class<?> type, BindingSchema.AnySetter any, Expr target,
            Expr key, Expr value) {
        if (!any.field()) {
            Method method = (Method) any.member();
            MethodDesc desc = MethodDesc.of(method);
            if (method.getDeclaringClass().isInterface()) {
                bc.invokeInterface(desc, target, key, value);
            } else {
                bc.invokeVirtual(desc, target, key, value);
            }
            return;
        }
        java.lang.reflect.Field field = (java.lang.reflect.Field) any.member();
        FieldDesc desc = FieldDesc.of(field);
        LocalVar stored = bc.localVar("stored", value);
        LocalVar map = bc.localVar("map", bc.get(target.field(desc)));
        bc.ifNull(map, t -> {
            switch (any.mapInit()) {
                case LINKED_HASH_MAP -> t.set(map, t.new_(ConstructorDesc.of(LinkedHashMap.class)));
                case NO_ARG_CONSTRUCTOR -> t.set(map, t.new_(ConstructorDesc.of(field.getType())));
                default -> t.throw_(t.new_(ConstructorDesc.of(JqMapperException.class, String.class),
                        Const.of("Cannot create the map of any-setter field '" + field.getName() + "' on "
                                + field.getDeclaringClass().getName())));
            }
            if (any.mapInit() == BindingSchema.MapInit.LINKED_HASH_MAP
                    || any.mapInit() == BindingSchema.MapInit.NO_ARG_CONSTRUCTOR) {
                t.set(target.field(desc), map);
            }
        });
        bc.invokeInterface(M_MAP_PUT, map, key, any.valueClass().isPrimitive() ? bc.box(stored) : stored);
    }

    private static Expr emitValue(BlockCreator bc, Class<?> value, boolean nested, boolean jackson, Expr cursor,
            Expr mapper, Expr reader, ClassDesc readerDesc) {
        LocalVar peek = bc.localVar("peek", bc.invokeVirtual(M_PEEK, cursor));
        Const isNull = Const.of(JqValues.JqCursor.ValueKind.NULL);
        if (value.isPrimitive()) {
            fallbackUnless(bc, bc.ne(peek, isNull));
        } else {
            bc.if_(bc.eq(peek, isNull), t -> {
                fallbackUnless(t, t.invokeVirtual(M_READ_NULL, cursor));
                t.return_(Const.ofNull(value));
            });
        }
        if (nested) {
            return bc.cast(bc.invokeVirtual(ClassMethodDesc.of(readerDesc, "readAt", MethodTypeDesc.of(
                    ClassDesc.of(Object.class.getName()), ClassDesc.of(CURSOR.getName()),
                    ClassDesc.of(JqMapper.class.getName()))), reader, cursor, mapper), value);
        }
        if (primitiveArray(value)) {
            return JjqProcessor.emitPrimitiveArrayValue(bc, value, cursor, jackson);
        }
        Const number = Const.of(JqValues.JqCursor.ValueKind.NUMBER);
        if (value == String.class) {
            fallbackUnless(bc, bc.eq(peek, Const.of(JqValues.JqCursor.ValueKind.STRING)));
            LocalVar text = bc.localVar("text", bc.invokeVirtual(M_READ_STRING, cursor));
            bc.ifNull(text, t -> t.throw_(t.getStaticField(FALLBACK)));
            return text;
        }
        Expr read;
        if (value == boolean.class || value == Boolean.class) {
            bc.if_(bc.ne(peek, Const.of(JqValues.JqCursor.ValueKind.TRUE)),
                    t -> fallbackUnless(t, t.eq(peek, Const.of(JqValues.JqCursor.ValueKind.FALSE))));
            fallbackUnless(bc, bc.invokeVirtual(M_READ_BOOLEAN, cursor));
            read = bc.invokeVirtual(M_BOOLEAN_VALUE, cursor);
        } else {
            fallbackUnless(bc, bc.eq(peek, number));
            boolean wide = value == long.class || value == Long.class;
            boolean floating = value == double.class || value == Double.class;
            fallbackUnless(bc, bc.invokeVirtual(wide ? M_READ_LONG : floating ? M_READ_DOUBLE : M_READ_INT, cursor));
            read = bc.invokeVirtual(wide ? M_LONG_VALUE : floating ? M_DOUBLE_VALUE : M_INT_VALUE, cursor);
        }
        return value.isPrimitive() ? read : bc.box(read);
    }

    private static void fallbackUnless(BlockCreator bc, Expr condition) {
        bc.ifNot(condition, b -> b.throw_(b.getStaticField(FALLBACK)));
    }

    private static boolean scalar(Class<?> type) {
        return type == String.class || type == int.class || type == Integer.class || type == long.class
                || type == Long.class || type == double.class || type == Double.class || type == boolean.class
                || type == Boolean.class;
    }

    private static boolean primitiveArray(Class<?> type) {
        return type.isArray() && type.getComponentType().isPrimitive();
    }

    /** A record whose components run no user code while they are decoded: its only user code is its constructor. */
    private static boolean leaf(Class<?> record) {
        for (RecordComponent component : record.getRecordComponents()) {
            Class<?> type = component.getType();
            if (!scalar(type) && !primitiveArray(type) && !type.isPrimitive()) {
                return false;
            }
        }
        return true;
    }

    private static Class<?> boxed(Class<?> primitive) {
        return java.lang.invoke.MethodType.methodType(primitive).wrap().returnType();
    }
}
