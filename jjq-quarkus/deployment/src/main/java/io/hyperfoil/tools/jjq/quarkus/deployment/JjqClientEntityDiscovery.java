package io.hyperfoil.tools.jjq.quarkus.deployment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;

import io.hyperfoil.tools.jjq.quarkus.deployment.JjqRestEntityBuildItem.Direction;

/**
 * JSON entities of a registered REST client interface. The REST client
 * publishes no endpoint model, so request entities are classified here,
 * conservatively: an entity is reported as resolved only when exactly one
 * parameter can be the body; anything else is a dynamic entity, which the
 * client provider binds from the type it receives at I/O time.
 */
final class JjqClientEntityDiscovery {

    private static final DotName HTTP_METHOD = DotName.createSimple("jakarta.ws.rs.HttpMethod");
    private static final DotName PATH = DotName.createSimple("jakarta.ws.rs.Path");
    private static final DotName CONSUMES = DotName.createSimple("jakarta.ws.rs.Consumes");
    private static final DotName PRODUCES = DotName.createSimple("jakarta.ws.rs.Produces");
    private static final DotName NOT_BODY = DotName.createSimple("io.quarkus.rest.client.reactive.NotBody");

    private static final Set<DotName> NON_ENTITY_ANNOTATIONS = Set.of(
            DotName.createSimple("jakarta.ws.rs.QueryParam"),
            DotName.createSimple("jakarta.ws.rs.PathParam"),
            DotName.createSimple("jakarta.ws.rs.HeaderParam"),
            DotName.createSimple("jakarta.ws.rs.CookieParam"),
            DotName.createSimple("jakarta.ws.rs.MatrixParam"),
            DotName.createSimple("jakarta.ws.rs.BeanParam"),
            DotName.createSimple("jakarta.ws.rs.core.Context"),
            DotName.createSimple("org.jboss.resteasy.reactive.RestQuery"),
            DotName.createSimple("org.jboss.resteasy.reactive.RestPath"),
            DotName.createSimple("org.jboss.resteasy.reactive.RestHeader"),
            DotName.createSimple("org.jboss.resteasy.reactive.RestCookie"),
            DotName.createSimple("org.jboss.resteasy.reactive.RestMatrix"),
            NOT_BODY);

    private static final Set<DotName> FORM_ANNOTATIONS = Set.of(
            DotName.createSimple("jakarta.ws.rs.FormParam"),
            DotName.createSimple("org.jboss.resteasy.reactive.RestForm"));

    private static final Set<String> NON_ENTITY_TYPES = Set.of(
            "kotlin.coroutines.Continuation",
            "org.jboss.resteasy.reactive.client.api.ClientRequestOptions");

    private JjqClientEntityDiscovery() {
    }

    static List<JjqRestEntityBuildItem> discover(IndexView index, ClassInfo client) {
        List<JjqRestEntityBuildItem> entities = new ArrayList<>();
        visit(index, client, pathOf(client.declaredAnnotation(PATH)), new HashSet<>(), entities);
        return entities;
    }

    private static void visit(IndexView index, ClassInfo client, String basePath, Set<DotName> visiting,
            List<JjqRestEntityBuildItem> entities) {
        if (!visiting.add(client.name())) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (ClassInfo declaring : hierarchy(index, client)) {
            Map<String, Type> bindings = JjqEntityTypes.bindings(index, client, declaring);
            for (MethodInfo method : declaring.methods()) {
                if (java.lang.reflect.Modifier.isStatic(method.flags()) || method.isSynthetic()
                        || !seen.add(method.name() + method.parameterTypes())) {
                    continue;
                }
                String path = basePath + pathOf(method.annotation(PATH));
                String verb = httpMethod(index, method);
                if (verb != null) {
                    String endpoint = client.name() + "#" + method.name();
                    response(method, bindings, verb, endpoint, entities);
                    request(index, method, bindings, verb, endpoint, path, declaring, entities);
                } else if (method.hasAnnotation(PATH) && method.returnType().kind() != Type.Kind.VOID) {
                    ClassInfo sub = index.getClassByName(method.returnType().name());
                    if (sub != null && sub.isInterface()) {
                        visit(index, sub, path, visiting, entities);
                    }
                }
            }
        }
        visiting.remove(client.name());
    }

    private static List<ClassInfo> hierarchy(IndexView index, ClassInfo client) {
        List<ClassInfo> all = new ArrayList<>();
        collect(index, client, new HashSet<>(), all);
        return all;
    }

    private static void collect(IndexView index, ClassInfo type, Set<DotName> seen, List<ClassInfo> all) {
        if (!seen.add(type.name())) {
            return;
        }
        all.add(type);
        for (DotName parent : type.interfaceNames()) {
            ClassInfo info = index.getClassByName(parent);
            if (info != null) {
                collect(index, info, seen, all);
            }
        }
    }

    private static String httpMethod(IndexView index, MethodInfo method) {
        for (AnnotationInstance annotation : method.declaredAnnotations()) {
            ClassInfo type = index.getClassByName(annotation.name());
            if (type == null) {
                String name = annotation.name().toString();
                if (name.startsWith("jakarta.ws.rs.") && Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD",
                        "OPTIONS").contains(annotation.name().local())) {
                    return annotation.name().local();
                }
                continue;
            }
            AnnotationInstance meta = type.declaredAnnotation(HTTP_METHOD);
            if (meta != null && meta.value() != null) {
                return meta.value().asString();
            }
        }
        return null;
    }

    private static void response(MethodInfo method, Map<String, Type> bindings, String verb, String endpoint,
            List<JjqRestEntityBuildItem> entities) {
        if (JjqEntityTypes.empty(method.returnType()) || !json(method, PRODUCES)) {
            return;
        }
        Type entity = JjqEntityTypes.unwrap(JjqEntityTypes.resolve(method.returnType(), bindings));
        entities.add(entity != null
                ? JjqRestEntityBuildItem.resolved(verb, endpoint, Direction.CLIENT_RESPONSE, entity)
                : JjqRestEntityBuildItem.dynamic(verb, endpoint, Direction.CLIENT_RESPONSE, "untyped-response"));
    }

    private static void request(IndexView index, MethodInfo method, Map<String, Type> bindings, String verb,
            String endpoint, String path, ClassInfo declaring, List<JjqRestEntityBuildItem> entities) {
        Set<String> templates = templateNames(path);
        List<Type> candidates = new ArrayList<>();
        boolean unnamed = false;
        for (int i = 0; i < method.parametersCount(); i++) {
            Set<DotName> annotations = new HashSet<>();
            for (AnnotationInstance annotation : method.annotations()) {
                if (annotation.target().kind() == AnnotationTarget.Kind.METHOD_PARAMETER
                        && annotation.target().asMethodParameter().position() == i) {
                    annotations.add(annotation.name());
                }
            }
            if (annotations.stream().anyMatch(FORM_ANNOTATIONS::contains)) {
                return;
            }
            Type type = method.parameterType(i);
            if (annotations.stream().anyMatch(a -> notBody(index, a))
                    || NON_ENTITY_TYPES.contains(type.name().toString())) {
                continue;
            }
            String name = method.parameterName(i);
            if (name == null) {
                unnamed = !templates.isEmpty();
            } else if (templates.contains(name)) {
                continue;
            }
            candidates.add(type);
        }
        if (candidates.isEmpty() || !json(method, CONSUMES)) {
            return;
        }
        if (candidates.size() > 1 || unnamed) {
            entities.add(JjqRestEntityBuildItem.dynamic(verb, endpoint, Direction.CLIENT_REQUEST,
                    "ambiguous-entity"));
            return;
        }
        entities.add(JjqRestEntityBuildItem.resolved(verb, endpoint, Direction.CLIENT_REQUEST,
                JjqEntityTypes.resolve(candidates.get(0), bindings)));
    }

    private static boolean notBody(IndexView index, DotName annotation) {
        if (NON_ENTITY_ANNOTATIONS.contains(annotation)) {
            return true;
        }
        ClassInfo type = index.getClassByName(annotation);
        return type != null && type.hasDeclaredAnnotation(NOT_BODY);
    }

    /** Whether the media types declared for the method (or its interface) can be JSON; undeclared means JSON. */
    private static boolean json(MethodInfo method, DotName mediaAnnotation) {
        AnnotationInstance declared = method.annotation(mediaAnnotation);
        if (declared == null || declared.target().kind() != AnnotationTarget.Kind.METHOD) {
            declared = method.declaringClass().declaredAnnotation(mediaAnnotation);
        }
        return declared == null || declared.value() == null || JjqEntityTypes.jsonMedia(declared.value().asStringArray());
    }

    private static String pathOf(AnnotationInstance path) {
        if (path == null || path.target().kind() == AnnotationTarget.Kind.METHOD_PARAMETER
                || path.value() == null) {
            return "";
        }
        String value = path.value().asString();
        return value.startsWith("/") ? value : "/" + value;
    }

    private static Set<String> templateNames(String path) {
        Set<String> names = new HashSet<>();
        int open = path.indexOf('{');
        while (open >= 0) {
            int close = path.indexOf('}', open);
            if (close < 0) {
                break;
            }
            String name = path.substring(open + 1, close);
            int colon = name.indexOf(':');
            names.add((colon < 0 ? name : name.substring(0, colon)).trim());
            open = path.indexOf('{', close);
        }
        return names;
    }
}
