package io.hyperfoil.tools.jjq.quarkus.deployment;

import java.lang.constant.ClassDesc;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jboss.logging.Logger;

import io.hyperfoil.tools.jjq.mapper.BindingSchema;
import io.hyperfoil.tools.jjq.mapper.DirectReader;
import io.hyperfoil.tools.jjq.mapper.DirectWriter;
import io.hyperfoil.tools.jjq.mapper.JqInclude;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.MappingProfile;
import io.hyperfoil.tools.jjq.mapper.spi.AnnotationBridge;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqBuildTimeConfig;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqDirectWrites;
import io.hyperfoil.tools.jjq.value.BytOutput;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.quarkus.deployment.GeneratedClassGizmo2Adaptor;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.GeneratedClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.pkg.builditem.CurateOutcomeBuildItem;
import io.quarkus.gizmo2.ClassOutput;
import io.quarkus.gizmo2.Const;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.Gizmo;
import io.quarkus.gizmo2.LocalVar;
import io.quarkus.gizmo2.desc.ClassMethodDesc;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.gizmo2.desc.FieldDesc;
import io.quarkus.gizmo2.desc.InterfaceMethodDesc;
import io.quarkus.gizmo2.desc.MethodDesc;

/**
 * Generates the bindings of the REST endpoint entities and the holder
 * that registers them on the application mapper.
 *
 * <p>The entities come from the endpoint models, which exist only after
 * bean discovery, while the mapper producer is a bean. The producer
 * therefore calls {@link #BINDINGS_CLASS} by name, and this step emits
 * that class and the codecs as plain generated classes.</p>
 */
public class JjqEndpointBindingsProcessor {

    private static final Logger LOG = Logger.getLogger(JjqEndpointBindingsProcessor.class);

    static final String BINDINGS_CLASS = "io.hyperfoil.tools.jjq.quarkus.generated.JjqEndpointBindings";

    @BuildStep
    void generateEndpointBindings(JjqBuildTimeConfig config, CurateOutcomeBuildItem curateOutcome,
            List<JjqRestEntityBuildItem> entities,
            BuildProducer<GeneratedClassBuildItem> generatedClasses,
            BuildProducer<ReflectiveClassBuildItem> reflective) {
        ClassOutput output = new GeneratedClassGizmo2Adaptor(generatedClasses, null, null, null, true);
        if (!config.restReplacement()) {
            generateBindings(output, List.of(), List.of());
            return;
        }
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        JqMapper.Builder probe = JqMapper.builder().profile(MappingProfile.QUARKUS_JACKSON_3)
                .failOnUnknownProperties(config.failOnUnknownProperties());
        for (String bridge : JjqProcessor.bridgeClassNames(curateOutcome.getApplicationModel().getDependencies())) {
            try {
                probe.bridge((AnnotationBridge) Class.forName(bridge, true, loader).getDeclaredConstructor()
                        .newInstance());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("jjq: cannot instantiate annotation bridge " + bridge, e);
            }
        }
        JqMapper probeMapper = probe.build();
        Map<Class<?>, JjqEntityTypes.Usage> reached = new LinkedHashMap<>();
        for (JjqRestEntityBuildItem entity : entities) {
            if (entity.isDynamic()) {
                continue;
            }
            java.lang.reflect.Type type = JjqEntityTypes.reflect(entity.getType(), loader);
            if (type != null) {
                JjqEntityTypes.reach(type, entity.getDirection().read(), probeMapper, reached);
            }
        }
        List<EndpointReport.Entry> report = EndpointReport.entityReportEntries(entities);
        long dynamic = report.stream().filter(e -> e.verdict() == EndpointReport.Verdict.DYNAMIC).count();
        LOG.infof("jjq: JSON entities: %d bound at build time, %d bound at I/O time", report.size() - dynamic,
                dynamic);
        for (EndpointReport.Entry entry : report) {
            if (entry.verdict() == EndpointReport.Verdict.DYNAMIC) {
                LOG.infof("jjq: %s %s %s binds at I/O time (%s)", entry.httpMethod(), entry.path(),
                        entry.direction(), entry.reason());
            }
        }
        Bindings bindings = generate(output, reached, probeMapper, config.directReaders());
        generateBindings(output, bindings.readers(), bindings.writers());
        for (Map.Entry<Class<?>, JjqEntityTypes.Usage> entry : reached.entrySet()) {
            String name = entry.getKey().getName();
            String reader = bindings.readerOf().get(entry.getKey());
            String writer = bindings.writerOf().get(entry.getKey());
            JjqEntityTypes.Usage usage = entry.getValue();
            if (usage.invalid != null) {
                LOG.warnf("jjq: endpoint type %s has no valid mapping (%s)", name, usage.invalid);
            }
            LOG.infof("jjq: endpoint binding %s: reader %s, writer %s", name,
                    usage.read ? (reader != null ? reader : "general") : "unused",
                    usage.write ? (writer != null ? writer : "general") : "unused");
            if (usage.read && reader == null || usage.write && writer == null) {
                reflective.produce(ReflectiveClassBuildItem.builder(name)
                        .methods().fields().constructors()
                        .reason("jjq: endpoint entity bound by the general mapper")
                        .build());
            }
        }
    }

    record Bindings(List<String> readers, List<String> writers, Map<Class<?>, String> readerOf,
            Map<Class<?>, String> writerOf) {
    }

    /**
     * Emits a reader for every reached type the mapper reads and a writer
     * for every reached type it writes, where the schema allows one; the
     * other types keep the mapper's general binding.
     */
    static Bindings generate(ClassOutput output, Map<Class<?>, JjqEntityTypes.Usage> reached, JqMapper probeMapper,
            boolean readersEnabled) {
        List<Class<?>> types = new ArrayList<>(reached.keySet());
        types.sort(Comparator.comparing(Class::getName));
        Map<Class<?>, String> readerOf = new LinkedHashMap<>();
        Map<Class<?>, String> writerOf = new LinkedHashMap<>();
        Map<Class<?>, Boolean> readerState = new LinkedHashMap<>();
        for (Class<?> type : types) {
            JjqEntityTypes.Usage usage = reached.get(type);
            if (usage.schema == null) {
                continue;
            }
            if (usage.read && readersEnabled && reader(output, type, usage.schema, probeMapper, readerState)) {
                readerOf.put(type, JjqProcessor.directReaderClassNameFor(type.getName()));
            }
            if (usage.write && writable(usage.schema)) {
                generateDirectWriter(output, type, usage.schema);
                writerOf.put(type, directWriterClassNameFor(type.getName()));
            }
        }
        return new Bindings(List.copyOf(readerOf.values()), List.copyOf(writerOf.values()), readerOf, writerOf);
    }

    private static boolean reader(ClassOutput output, Class<?> type, BindingSchema schema, JqMapper probeMapper,
            Map<Class<?>, Boolean> state) {
        Boolean known = state.get(type);
        if (known != null) {
            return known;
        }
        boolean generated = false;
        if (schema.eligibleForDirectReader()) {
            boolean helpers = true;
            for (Class<?> helper : JjqProcessor.nestedHelperTypes(type, schema, probeMapper)) {
                helpers &= reader(output, helper, probeMapper.bindingSchemaFor(helper), probeMapper, state);
            }
            if (helpers) {
                try {
                    JjqProcessor.generateDirectReader(output, type, schema);
                    generated = true;
                } catch (IllegalArgumentException e) {
                    LOG.debugf("jjq: %s", e.getMessage());
                }
            }
        }
        state.put(type, generated);
        return generated;
    }

    public static String directWriterClassNameFor(String className) {
        int dot = className.lastIndexOf('.');
        String pkg = dot < 0 ? "" : className.substring(0, dot + 1);
        String binary = dot < 0 ? className : className.substring(dot + 1);
        return pkg + binary.replace('$', '_') + "_DirectWriter";
    }

    /** Whether {@link #generateDirectWriter} can emit every property of an eligible schema. */
    static boolean writable(BindingSchema schema) {
        if (!schema.eligibleForDirectWriter()) {
            return false;
        }
        for (BindingSchema.WriteProperty property : schema.serializationFields()) {
            if (property.inclusion() != JqInclude.Include.ALWAYS || emitter(property) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * The {@link JjqDirectWrites} method for a property, mirroring the
     * per-kind dispatch of the mapper's class mapping; null for the kinds
     * that only the mapping can render (enums and custom shapes).
     */
    private static MethodDesc emitter(BindingSchema.WriteProperty property) {
        Class<?> type = property.javaType();
        return switch (property.kind()) {
            case STRING -> writes("string", String.class);
            case INT, LONG, SHORT, BYTE -> writes("integral", type.isPrimitive() ? type : Number.class);
            case DOUBLE, FLOAT -> writes("floating", type.isPrimitive() ? type : Number.class);
            case BOOLEAN -> writes("bool", type.isPrimitive() ? boolean.class : Boolean.class);
            case CHAR -> type.isPrimitive() ? writes("character", char.class) : writes("text", Object.class);
            case UUID, INSTANT, LOCAL_DATE, LOCAL_TIME, LOCAL_DATE_TIME, OFFSET_DATE_TIME, ZONED_DATE_TIME,
                    DURATION, PERIOD, YEAR, YEAR_MONTH, MONTH_DAY, OFFSET_TIME, ZONE_ID, ZONE_OFFSET, URI, URL ->
                writes("text", Object.class);
            case RECORD, DEFAULT -> mapperWrites("mapped", Object.class);
            case LIST, SET -> mapperWrites("collection", Object.class);
            case MAP -> mapperWrites("map", Map.class);
            case OPTIONAL -> mapperWrites("optional", java.util.Optional.class);
            case ARRAY -> type == int[].class ? writes("ints", int[].class)
                    : type == long[].class ? writes("longs", long[].class)
                    : mapperWrites("tree", Object.class);
            case BIG_DECIMAL, BIG_INTEGER -> mapperWrites("tree", Object.class);
            default -> null;
        };
    }

    private static MethodDesc writes(String name, Class<?> valueType) {
        return MethodDesc.of(JjqDirectWrites.class, name, void.class, BytOutput.class, valueType);
    }

    private static MethodDesc mapperWrites(String name, Class<?> valueType) {
        return MethodDesc.of(JjqDirectWrites.class, name, void.class, BytOutput.class, valueType, JqMapper.class);
    }

    /**
     * Emits a {@link DirectWriter} for one type from its serialization
     * schema: the keys are constants in schema order, each value is read
     * through the member the mapper itself reads and written by the
     * {@link JjqDirectWrites} method of its kind.
     */
    private static final MethodDesc M_ENTRIES = MethodDesc.of(JjqDirectWrites.class, "entries", void.class,
            BytOutput.class, java.util.Map.class, JqMapper.class, boolean.class);

    static void generateDirectWriter(ClassOutput output, Class<?> type, BindingSchema schema) {
        if (!writable(schema)) {
            throw new IllegalArgumentException("jjq: " + type.getName() + " is not direct-writer eligible: "
                    + String.join("; ", schema.directWriterIneligibilityReasons()));
        }
        List<BindingSchema.WriteProperty> properties = schema.serializationFields();
        MethodDesc mWriteBytes = MethodDesc.of(BytOutput.class, "writeBytes", void.class, byte[].class);
        MethodDesc mWriteByte = MethodDesc.of(BytOutput.class, "writeByte", void.class, int.class);
        Gizmo gizmo = Gizmo.create(output).withDebugInfo(false).withParameters(false);
        gizmo.class_(directWriterClassNameFor(type.getName()), cc -> {
            cc.implements_(DirectWriter.class);
            List<FieldDesc> keys = new ArrayList<>(properties.size());
            for (int i = 0; i < properties.size(); i++) {
                keys.add(cc.field("k" + i, fc -> fc.setType(byte[].class)));
            }
            cc.constructor(mc -> mc.body(bc -> {
                bc.invokeSpecial(ConstructorDesc.of(Object.class), mc.this_());
                for (int i = 0; i < properties.size(); i++) {
                    bc.set(mc.this_().field(keys.get(i)), bc.invokeVirtual(
                            MethodDesc.of(String.class, "getBytes", byte[].class, Charset.class),
                            Const.of(key(properties.get(i).wireName(), i == 0 ? '{' : ',')),
                            bc.getStaticField(FieldDesc.of(StandardCharsets.class, "UTF_8"))));
                }
                bc.return_();
            }));
            cc.method("type", mc -> {
                mc.returning(Class.class);
                mc.body(bc -> bc.return_(Const.of(type)));
            });
            cc.method("write", mc -> {
                var value = mc.parameter("value", Object.class);
                var out = mc.parameter("out", BytOutput.class);
                var mapper = mc.parameter("mapper", JqMapper.class);
                mc.body(bc -> {
                    LocalVar bound = bc.localVar("bound", bc.cast(value, type));
                    if (properties.isEmpty()) {
                        bc.invokeVirtual(mWriteByte, out, Const.of((int) '{'));
                    }
                    for (int i = 0; i < properties.size(); i++) {
                        BindingSchema.WriteProperty property = properties.get(i);
                        bc.invokeVirtual(mWriteBytes, out, bc.get(mc.this_().field(keys.get(i))));
                        Expr read = property.accessor() != null ? invoke(bc, property.accessor(), bound)
                                : bc.get(bound.field(FieldDesc.of(property.field())));
                        MethodDesc emitter = emitter(property);
                        if (emitter.parameterCount() == 3) {
                            bc.invokeStatic(emitter, List.of(out, read, mapper));
                        } else {
                            bc.invokeStatic(emitter, List.of(out, read));
                        }
                    }
                    BindingSchema.AnyGetter any = schema.anyGetter();
                    if (any != null) {
                        Expr entries = any.field()
                                ? bc.get(bound.field(FieldDesc.of((java.lang.reflect.Field) any.member())))
                                : invoke(bc, (java.lang.reflect.Method) any.member(), bound);
                        bc.invokeStatic(M_ENTRIES, List.of(out, entries, mapper, Const.of(!properties.isEmpty())));
                    }
                    bc.invokeVirtual(mWriteByte, out, Const.of((int) '}'));
                    bc.return_();
                });
            });
        });
    }

    private static Expr invoke(io.quarkus.gizmo2.creator.BlockCreator bc, Method accessor, Expr bound) {
        Class<?> owner = accessor.getDeclaringClass();
        ClassDesc ownerDesc = ClassDesc.ofDescriptor(owner.descriptorString());
        return owner.isInterface()
                ? bc.invokeInterface(InterfaceMethodDesc.of(ownerDesc, accessor.getName(),
                        accessor.getReturnType()), bound)
                : bc.invokeVirtual(ClassMethodDesc.of(ownerDesc, accessor.getName(),
                        accessor.getReturnType()), bound);
    }

    private static String key(String wireName, char prefix) {
        BytOutput out = new BytOutput(wireName.length() * 3 + 4);
        out.writeByte(prefix);
        JqValues.appendJsonString(out, wireName);
        out.writeByte(':');
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Emits the holder: {@code static void register(JqMapper.Builder)},
     * with one direct construction and registration per generated codec.
     */
    static void generateBindings(ClassOutput output, List<String> readers, List<String> writers) {
        Gizmo gizmo = Gizmo.create(output).withDebugInfo(false).withParameters(false);
        gizmo.class_(BINDINGS_CLASS, cc -> cc.staticMethod("register", mc -> {
            var builder = mc.parameter("builder", JqMapper.Builder.class);
            mc.body(bc -> {
                for (String reader : readers) {
                    bc.invokeVirtual(MethodDesc.of(JqMapper.Builder.class, "registerDirectReader",
                            JqMapper.Builder.class, DirectReader.class), builder, bc.new_(ClassDesc.of(reader)));
                }
                for (String writer : writers) {
                    bc.invokeVirtual(MethodDesc.of(JqMapper.Builder.class, "registerDirectWriter",
                            JqMapper.Builder.class, DirectWriter.class), builder, bc.new_(ClassDesc.of(writer)));
                }
                bc.return_();
            });
        }));
    }
}
