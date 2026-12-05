package io.hyperfoil.tools.jjq.mapper;

import io.hyperfoil.tools.jjq.mapper.spi.AnnotationBridge;
import io.hyperfoil.tools.jjq.value.JqValue;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The any-setter and any-getter of a mapped class, resolved once: the
 * member, its kind and its types against the concrete class.
 */
final class AnyMembers {

    private AnyMembers() {}

    /** How a null any-setter map field gets its map on the first extra key. */
    enum MapInit { NONE, LINKED_HASH_MAP, NO_ARG_CONSTRUCTOR, UNCONSTRUCTIBLE }

    static final class Setter {
        final Member member;
        final Class<?> keyType;
        final Type valueType;
        final Class<?> valueRaw;
        final TypeConverter.Kind valueKind;
        final MapInit mapInit;
        private final MethodHandle method;
        private final MethodHandle fieldGetter;
        private final MethodHandle fieldSetter;
        private final MethodHandle mapConstructor;

        private Setter(Member member, Class<?> keyType, Type valueType, MapInit mapInit, MethodHandle method,
                       MethodHandle fieldGetter, MethodHandle fieldSetter, MethodHandle mapConstructor) {
            this.member = member;
            this.keyType = keyType;
            this.valueType = valueType;
            this.valueRaw = TypeConverter.rawClass(valueType);
            this.valueKind = TypeConverter.resolveKind(valueRaw, valueType);
            this.mapInit = mapInit;
            this.method = method;
            this.fieldGetter = fieldGetter;
            this.fieldSetter = fieldSetter;
            this.mapConstructor = mapConstructor;
        }

        boolean isField() { return member instanceof Field; }

        /** True when the handler takes whatever the document holds (a tree value or its plain Java form). */
        boolean untyped() { return valueRaw == Object.class || valueRaw == JqValue.class; }

        Object convert(JqValue value, JqMapper mapper) {
            if (valueRaw == JqValue.class) return value;
            if (valueRaw == Object.class) return value.toJavaObject();
            return TypeConverter.toJava(value, valueRaw, valueType, mapper);
        }

        /** Hand one extra entry to the member. Exceptions of user code propagate unwrapped. */
        @SuppressWarnings("unchecked")
        void apply(Object instance, String key, Object value) throws Throwable {
            if (method != null) {
                method.invoke(instance, key, value);
                return;
            }
            Map<Object, Object> map = (Map<Object, Object>) fieldGetter.invoke(instance);
            if (map == null) {
                if (mapConstructor == null) {
                    throw new JqMapperException("Cannot create the map of any-setter field '" + member.getName()
                            + "' on " + member.getDeclaringClass().getName());
                }
                map = (Map<Object, Object>) mapConstructor.invoke();
                fieldSetter.invoke(instance, map);
            }
            map.put(key, value);
        }
    }

    static final class Getter {
        final Member member;
        final Type valueType;
        final boolean returnsMap;
        final MethodHandle read;

        private Getter(Member member, Type valueType, boolean returnsMap, MethodHandle read) {
            this.member = member;
            this.valueType = valueType;
            this.returnsMap = returnsMap;
            this.read = read;
        }

        boolean isField() { return member instanceof Field; }
    }

    static AnnotatedElement setterElement(Class<?> type, List<AnnotationBridge> bridges) {
        for (Method m : type.getMethods()) {
            if (m.isAnnotationPresent(JqAnySetter.class)) return m;
        }
        for (AnnotationBridge bridge : bridges) {
            AnnotatedElement element = bridge.resolveAnySetterElement(type);
            if (element != null) return element;
        }
        return null;
    }

    static AnnotatedElement getterElement(Class<?> type, List<AnnotationBridge> bridges) {
        for (Method m : type.getMethods()) {
            if (m.isAnnotationPresent(JqAnyGetter.class)) return m;
        }
        for (AnnotationBridge bridge : bridges) {
            AnnotatedElement element = bridge.resolveAnyGetterElement(type);
            if (element != null) return element;
        }
        return null;
    }

    static Setter setter(Class<?> type, AnnotatedElement element) {
        if (element == null) return null;
        if (element instanceof Method m) {
            Class<?>[] params = m.getParameterTypes();
            if (Modifier.isStatic(m.getModifiers()) || params.length != 2
                    || (params[0] != String.class && params[0] != Object.class)) {
                throw new JqMapperException("Any-setter must be a non-static (String|Object, value) method: "
                        + type.getName() + "#" + m.getName());
            }
            Type value = resolve(m.getGenericParameterTypes()[1], type);
            return new Setter(m, params[0], value, MapInit.NONE, unreflect(type, m), null, null, null);
        }
        if (element instanceof Field f) {
            Class<?> raw = f.getType();
            if (Modifier.isStatic(f.getModifiers()) || !Map.class.isAssignableFrom(raw)) {
                throw new JqMapperException("Any-setter field must be a Map; " + raw.getName()
                        + " is not supported: " + type.getName() + "#" + f.getName());
            }
            Type generic = resolve(f.getGenericType(), type);
            Type key = Object.class;
            Type value = Object.class;
            if (generic instanceof ParameterizedType p && p.getActualTypeArguments().length == 2) {
                key = p.getActualTypeArguments()[0];
                value = p.getActualTypeArguments()[1];
            }
            if (key != String.class && key != Object.class) {
                throw new JqMapperException("Any-setter map keys must be String or Object; " + key.getTypeName()
                        + " is not supported: " + type.getName() + "#" + f.getName());
            }
            MethodHandles.Lookup lookup = lookupIn(f.getDeclaringClass());
            MethodHandle constructor = null;
            MapInit init = MapInit.UNCONSTRUCTIBLE;
            try {
                MethodHandle getter = lookup.unreflectGetter(f);
                MethodHandle setter = null;
                if (!Modifier.isFinal(f.getModifiers())) {
                    setter = lookup.unreflectSetter(f);
                    if (raw == Map.class || raw == LinkedHashMap.class) {
                        constructor = MethodHandles.lookup().findConstructor(LinkedHashMap.class,
                                java.lang.invoke.MethodType.methodType(void.class));
                        init = MapInit.LINKED_HASH_MAP;
                    } else if (!raw.isInterface() && !Modifier.isAbstract(raw.getModifiers())) {
                        try {
                            constructor = lookupIn(raw).unreflectConstructor(raw.getDeclaredConstructor());
                            init = MapInit.NO_ARG_CONSTRUCTOR;
                        } catch (NoSuchMethodException | IllegalAccessException | RuntimeException e) {
                            // stays unconstructible: reported on the first extra key
                        }
                    }
                }
                return new Setter(f, TypeConverter.rawClass(key), value, init, null, getter, setter, constructor);
            } catch (ReflectiveOperationException e) {
                throw new JqMapperException("Cannot access any-setter field " + f.getName()
                        + " on " + type.getName(), e);
            }
        }
        throw new JqMapperException("Any-setter on " + element + " is not supported (only methods and Map fields): "
                + type.getName());
    }

    static Getter getter(Class<?> type, AnnotatedElement element) {
        if (element == null) return null;
        if (element instanceof Method m) {
            if (Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 0) {
                throw new JqMapperException("Any-getter must be a non-static no-arg method: "
                        + type.getName() + "#" + m.getName());
            }
            Class<?> rt = m.getReturnType();
            boolean map = Map.class.isAssignableFrom(rt);
            if (!map && !io.hyperfoil.tools.jjq.value.JqObject.class.isAssignableFrom(rt)) {
                throw new JqMapperException("Any-getter must return Map<String, ?> or JqObject: "
                        + type.getName() + "#" + m.getName());
            }
            return new Getter(m, mapValue(resolve(m.getGenericReturnType(), type)), map, unreflect(type, m));
        }
        if (element instanceof Field f) {
            if (Modifier.isStatic(f.getModifiers()) || !Map.class.isAssignableFrom(f.getType())) {
                throw new JqMapperException("Any-getter field must be a Map; " + f.getType().getName()
                        + " is not supported: " + type.getName() + "#" + f.getName());
            }
            try {
                return new Getter(f, mapValue(resolve(f.getGenericType(), type)), true,
                        lookupIn(f.getDeclaringClass()).unreflectGetter(f));
            } catch (IllegalAccessException e) {
                throw new JqMapperException("Cannot access any-getter field " + f.getName()
                        + " on " + type.getName(), e);
            }
        }
        throw new JqMapperException("Any-getter on " + element + " is not supported: " + type.getName());
    }

    private static Type mapValue(Type map) {
        return map instanceof ParameterizedType p && p.getActualTypeArguments().length == 2
                ? p.getActualTypeArguments()[1] : Object.class;
    }

    private static MethodHandle unreflect(Class<?> type, Method m) {
        try {
            return lookupIn(m.getDeclaringClass()).unreflect(m);
        } catch (IllegalAccessException e) {
            throw new JqMapperException("Cannot access " + m.getName() + " on " + type.getName(), e);
        }
    }

    private static MethodHandles.Lookup lookupIn(Class<?> declaring) {
        try {
            return MethodHandles.privateLookupIn(declaring, MethodHandles.lookup());
        } catch (IllegalAccessException | SecurityException e) {
            return MethodHandles.publicLookup();
        }
    }

    /** {@code declared} with the type variables of {@code concrete}'s superclasses bound. */
    static Type resolve(Type declared, Class<?> concrete) {
        Map<TypeVariable<?>, Type> bindings = new HashMap<>();
        for (Class<?> c = concrete; c != null; c = c.getSuperclass()) {
            if (c.getGenericSuperclass() instanceof ParameterizedType p) {
                TypeVariable<?>[] vars = ((Class<?>) p.getRawType()).getTypeParameters();
                Type[] args = p.getActualTypeArguments();
                for (int i = 0; i < vars.length; i++) bindings.put(vars[i], bind(args[i], bindings));
            }
        }
        return bind(declared, bindings);
    }

    private static Type bind(Type type, Map<TypeVariable<?>, Type> bindings) {
        if (type instanceof TypeVariable<?> variable) {
            Type bound = bindings.get(variable);
            return bound != null ? bound : TypeConverter.rawClass(variable.getBounds()[0]);
        }
        if (type instanceof ParameterizedType p) {
            Type[] args = p.getActualTypeArguments();
            Type[] resolved = new Type[args.length];
            boolean changed = false;
            for (int i = 0; i < args.length; i++) {
                resolved[i] = bind(args[i], bindings);
                changed |= resolved[i] != args[i];
            }
            return changed ? new Parameterized(p.getRawType(), resolved, p.getOwnerType()) : p;
        }
        return type;
    }

    private record Parameterized(Type rawType, Type[] arguments, Type ownerType) implements ParameterizedType {
        @Override public Type[] getActualTypeArguments() { return arguments.clone(); }
        @Override public Type getRawType() { return rawType; }
        @Override public Type getOwnerType() { return ownerType; }
        @Override public String getTypeName() {
            StringBuilder sb = new StringBuilder(rawType.getTypeName()).append('<');
            for (int i = 0; i < arguments.length; i++) sb.append(i == 0 ? "" : ", ").append(arguments[i].getTypeName());
            return sb.append('>').toString();
        }
    }
}
