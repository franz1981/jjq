package io.hyperfoil.tools.jjq.quarkus.deployment;

import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.Type;
import org.jboss.jandex.TypeVariable;

import io.hyperfoil.tools.jjq.mapper.BindingSchema;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqMapperException;
import io.hyperfoil.tools.jjq.mapper.TypeConverter;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.quarkus.deployment.util.JandexUtil;

/**
 * Endpoint entity types: resolution of Jandex types against the concrete
 * resource class or client interface, removal of the wrappers the
 * framework unwraps, and the walk over the types a binding reaches.
 */
public final class JjqEntityTypes {

    private static final Set<DotName> ASYNC_WRAPPERS = Set.of(
            DotName.createSimple("io.smallrye.mutiny.Uni"),
            DotName.createSimple("io.smallrye.mutiny.Multi"),
            DotName.createSimple("java.util.concurrent.CompletionStage"),
            DotName.createSimple("java.util.concurrent.CompletableFuture"),
            DotName.createSimple("org.jboss.resteasy.reactive.RestResponse"),
            DotName.createSimple("org.jboss.resteasy.reactive.RestMulti"));

    private static final DotName RESPONSE = DotName.createSimple("jakarta.ws.rs.core.Response");

    private JjqEntityTypes() {
    }

    /**
     * Type variable bindings of {@code declaring} as seen from
     * {@code actual}, by variable name; empty when the two are the same
     * class or the hierarchy cannot be resolved from the index.
     */
    public static Map<String, Type> bindings(IndexView index, ClassInfo actual, ClassInfo declaring) {
        List<TypeVariable> variables = declaring.typeParameters();
        if (variables.isEmpty() || actual.name().equals(declaring.name())) {
            return Map.of();
        }
        List<Type> arguments;
        try {
            arguments = JandexUtil.resolveTypeParameters(actual.name(), declaring.name(), index);
        } catch (RuntimeException e) {
            return Map.of();
        }
        if (arguments.size() != variables.size()) {
            return Map.of();
        }
        Map<String, Type> bindings = new HashMap<>();
        for (int i = 0; i < variables.size(); i++) {
            bindings.put(variables.get(i).identifier(), arguments.get(i));
        }
        return bindings;
    }

    public static Type resolve(Type type, Map<String, Type> bindings) {
        switch (type.kind()) {
            case TYPE_VARIABLE: {
                Type bound = bindings.get(type.asTypeVariable().identifier());
                return bound != null ? bound : type;
            }
            case UNRESOLVED_TYPE_VARIABLE: {
                Type bound = bindings.get(type.asUnresolvedTypeVariable().identifier());
                return bound != null ? bound : type;
            }
            case PARAMETERIZED_TYPE: {
                List<Type> arguments = type.asParameterizedType().arguments();
                Type[] resolved = new Type[arguments.size()];
                for (int i = 0; i < resolved.length; i++) {
                    resolved[i] = resolve(arguments.get(i), bindings);
                }
                return org.jboss.jandex.ParameterizedType.create(type.name(), resolved, null);
            }
            case ARRAY: {
                org.jboss.jandex.ArrayType array = type.asArrayType();
                return org.jboss.jandex.ArrayType.create(resolve(array.constituent(), bindings), array.dimensions());
            }
            default:
                return type;
        }
    }

    /**
     * The entity inside the wrappers the framework unwraps; null when
     * it is only known at I/O time.
     */
    public static Type unwrap(Type type) {
        Type current = unwrapped(type);
        if (current.kind() == Type.Kind.VOID || ASYNC_WRAPPERS.contains(current.name())
                || RESPONSE.equals(current.name()) || current.name().toString().equals("java.lang.Object")) {
            return null;
        }
        return current;
    }

    /** Whether a return type carries no entity: {@code void} or a wrapped {@code Void}. */
    public static boolean empty(Type type) {
        Type current = unwrapped(type);
        return current.kind() == Type.Kind.VOID || current.name().toString().equals("java.lang.Void");
    }

    private static Type unwrapped(Type type) {
        Type current = type;
        while (current.kind() == Type.Kind.PARAMETERIZED_TYPE && ASYNC_WRAPPERS.contains(current.name())) {
            List<Type> arguments = current.asParameterizedType().arguments();
            if (arguments.size() != 1) {
                break;
            }
            current = arguments.get(0);
        }
        return current;
    }

    /** Whether declared media types can be JSON; none declared means JSON. */
    public static boolean jsonMedia(String[] mediaTypes) {
        if (mediaTypes == null || mediaTypes.length == 0) {
            return true;
        }
        for (String mediaType : mediaTypes) {
            if (mediaType.contains("json") || mediaType.contains("*/*")) {
                return true;
            }
        }
        return false;
    }

    /** The reflection view of a resolved Jandex type, or null when it has type variables or unknown classes. */
    static java.lang.reflect.Type reflect(Type type, ClassLoader loader) {
        try {
            switch (type.kind()) {
                case PRIMITIVE:
                    return switch (type.asPrimitiveType().primitive()) {
                        case BOOLEAN -> boolean.class;
                        case BYTE -> byte.class;
                        case CHAR -> char.class;
                        case SHORT -> short.class;
                        case INT -> int.class;
                        case LONG -> long.class;
                        case FLOAT -> float.class;
                        case DOUBLE -> double.class;
                    };
                case CLASS:
                    return Class.forName(type.name().toString(), false, loader);
                case ARRAY: {
                    org.jboss.jandex.ArrayType array = type.asArrayType();
                    java.lang.reflect.Type element = reflect(array.constituent(), loader);
                    if (!(element instanceof Class<?> elementClass)) {
                        return null;
                    }
                    Class<?> result = elementClass;
                    for (int i = 0; i < array.dimensions(); i++) {
                        result = result.arrayType();
                    }
                    return result;
                }
                case PARAMETERIZED_TYPE: {
                    Class<?> raw = Class.forName(type.name().toString(), false, loader);
                    List<Type> arguments = type.asParameterizedType().arguments();
                    java.lang.reflect.Type[] resolved = new java.lang.reflect.Type[arguments.size()];
                    for (int i = 0; i < resolved.length; i++) {
                        resolved[i] = reflect(arguments.get(i), loader);
                        if (resolved[i] == null) {
                            return null;
                        }
                    }
                    return new Parameterized(raw, resolved);
                }
                case WILDCARD_TYPE: {
                    Type bound = type.asWildcardType().extendsBound();
                    return bound == null ? Object.class : reflect(bound, loader);
                }
                default:
                    return null;
            }
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    /** How the bindings of one reachable type are used. */
    static final class Usage {
        boolean read;
        boolean write;
        BindingSchema schema;
        String invalid;
    }

    /**
     * Adds the mapped types reachable from an entity type: map keys and
     * values, array components, collection elements, {@code Optional}
     * contents and the properties of each mapped type, in the entity's
     * direction. The {@code reached} map doubles as the cycle guard.
     */
    static void reach(java.lang.reflect.Type type, boolean read, JqMapper probe, Map<Class<?>, Usage> reached) {
        if (type instanceof ParameterizedType parameterized) {
            if (!(parameterized.getRawType() instanceof Class<?> raw)) {
                return;
            }
            if (Collection.class.isAssignableFrom(raw) || Map.class.isAssignableFrom(raw) || raw == Optional.class) {
                for (java.lang.reflect.Type argument : parameterized.getActualTypeArguments()) {
                    reach(argument, read, probe, reached);
                }
            }
            return;
        }
        if (!(type instanceof Class<?> raw)) {
            return;
        }
        if (raw.isArray()) {
            reach(raw.getComponentType(), read, probe, reached);
            return;
        }
        if (!mapped(raw)) {
            return;
        }
        Usage usage = reached.get(raw);
        boolean seen = usage != null && (read ? usage.read : usage.write);
        if (usage == null) {
            usage = new Usage();
            reached.put(raw, usage);
            try {
                usage.schema = probe.bindingSchemaFor(raw);
            } catch (JqMapperException e) {
                usage.invalid = e.getMessage();
            }
        }
        if (read) {
            usage.read = true;
        } else {
            usage.write = true;
        }
        if (seen || usage.schema == null) {
            return;
        }
        if (read) {
            for (BindingSchema.Field field : usage.schema.fields()) {
                reach(field.genericType(), true, probe, reached);
            }
            if (usage.schema.anySetter() != null) {
                reach(usage.schema.anySetter().valueType(), true, probe, reached);
            }
        } else {
            for (BindingSchema.WriteProperty property : usage.schema.serializationFields()) {
                reach(property.genericType(), false, probe, reached);
            }
            if (usage.schema.anyGetter() != null) {
                reach(usage.schema.anyGetter().valueType(), false, probe, reached);
            }
        }
    }

    /** Whether the mapper binds the class through a class mapping (the mapper's own routing rule). */
    static boolean mapped(Class<?> type) {
        TypeConverter.Kind kind = TypeConverter.resolveKind(type, type);
        if (kind == TypeConverter.Kind.RECORD) {
            return true;
        }
        if (kind != TypeConverter.Kind.DEFAULT || type.isInterface() || type.isPrimitive() || type == Object.class
                || Modifier.isAbstract(type.getModifiers()) || JqValue.class.isAssignableFrom(type)
                || Number.class.isAssignableFrom(type) || type == Boolean.class || type == Character.class) {
            return false;
        }
        String name = type.getName();
        return !(name.startsWith("java.") || name.startsWith("jdk.") || name.startsWith("sun.")
                || name.startsWith("io.vertx.core.json."));
    }

    private record Parameterized(Class<?> raw, java.lang.reflect.Type[] arguments) implements ParameterizedType {

        @Override
        public java.lang.reflect.Type[] getActualTypeArguments() {
            return arguments.clone();
        }

        @Override
        public java.lang.reflect.Type getRawType() {
            return raw;
        }

        @Override
        public java.lang.reflect.Type getOwnerType() {
            return raw.getDeclaringClass();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ParameterizedType that && raw.equals(that.getRawType())
                    && Objects.equals(getOwnerType(), that.getOwnerType())
                    && Arrays.equals(arguments, that.getActualTypeArguments());
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(arguments) ^ Objects.hashCode(getOwnerType()) ^ raw.hashCode();
        }

        @Override
        public String toString() {
            return raw.getName() + Arrays.toString(arguments);
        }
    }
}
