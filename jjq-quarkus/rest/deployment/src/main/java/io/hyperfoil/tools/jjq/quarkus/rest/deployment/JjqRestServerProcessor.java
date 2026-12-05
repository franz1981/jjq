package io.hyperfoil.tools.jjq.quarkus.rest.deployment;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;
import org.jboss.resteasy.reactive.common.model.MethodParameter;
import org.jboss.resteasy.reactive.common.model.ParameterType;
import org.jboss.resteasy.reactive.common.model.ResourceMethod;

import io.hyperfoil.tools.jjq.jakarta.JqBadRequestException;
import io.hyperfoil.tools.jjq.jakarta.JqBadRequestExceptionMapper;
import io.hyperfoil.tools.jjq.jakarta.JqValueParamConverterProvider;
import io.hyperfoil.tools.jjq.quarkus.deployment.JjqEntityTypes;
import io.hyperfoil.tools.jjq.quarkus.deployment.JjqProcessor;
import io.hyperfoil.tools.jjq.quarkus.deployment.JjqRestEntityBuildItem;
import io.hyperfoil.tools.jjq.quarkus.deployment.JjqRestEntityBuildItem.Direction;
import io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqJsonServerMessageBodyReader;
import io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqJsonServerMessageBodyWriter;
import io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqServerMessageBodyReader;
import io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqServerMessageBodyWriter;
import io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqValueServerMessageBodyReader;
import io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqValueServerMessageBodyWriter;
import io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqVertxJsonServerMessageBodyReader;
import io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqVertxJsonServerMessageBodyWriter;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqBuildTimeConfig;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.pkg.builditem.CurateOutcomeBuildItem;
import io.quarkus.resteasy.reactive.common.deployment.ServerDefaultProducesHandlerBuildItem;
import io.quarkus.resteasy.reactive.server.deployment.ResteasyReactiveResourceMethodEntriesBuildItem;
import io.quarkus.resteasy.reactive.spi.ExceptionMapperBuildItem;
import io.quarkus.resteasy.reactive.spi.MessageBodyReaderBuildItem;
import io.quarkus.resteasy.reactive.spi.MessageBodyWriterBuildItem;
import io.quarkus.resteasy.reactive.spi.ParamConverterBuildItem;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.RuntimeType;

/**
 * Quarkus REST server side of {@code jjq-quarkus}, activated with
 * {@code quarkus-rest}: provider registration and, in replacement mode,
 * default JSON negotiation and the entities of the resource methods.
 */
public class JjqRestServerProcessor {

    private static final DotName SINGLETON = DotName.createSimple(Singleton.class.getName());

    private static final String JSON = "application/json";

    /** The media types the Quarkus REST Jackson providers are registered for. */
    private static final List<String> REPLACEMENT_MEDIA_TYPES = List.of(JSON, "application/x-ndjson",
            "application/stream+json");

    /** Wire type for RFC 9457 problem details (no JAX-RS constant exists). */
    private static final String PROBLEM_JSON = "application/problem+json";

    /**
     * Never loaded as a class (the application may not have http-problem):
     * registration below passes this name as a string only.
     */
    private static final String HTTP_PROBLEM_CLASS = "io.quarkiverse.httpproblem.HttpProblem";

    @BuildStep
    void registerRestProviders(JjqBuildTimeConfig config,
            CurateOutcomeBuildItem curateOutcome,
            BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<MessageBodyReaderBuildItem> additionalReaders,
            BuildProducer<MessageBodyWriterBuildItem> additionalWriters,
            BuildProducer<ParamConverterBuildItem> paramConverters,
            BuildProducer<ExceptionMapperBuildItem> exceptionMappers) {
        boolean replacement = config.restReplacement();
        String objectReader = replacement ? JjqJsonServerMessageBodyReader.class.getName()
                : JjqServerMessageBodyReader.class.getName();
        String objectWriter = replacement ? JjqJsonServerMessageBodyWriter.class.getName()
                : JjqServerMessageBodyWriter.class.getName();
        // Providers from dependency jars are outside application scanning,
        // so register them as beans explicitly (this is what carries the
        // injected shared mapper to the serving instances); the serialiser
        // entries below need explicit registration for the same reason.
        // Portable jjq-jakarta MessageBodyReader/Writer classes are
        // deliberately NOT CDI beans in Quarkus: their @Provider
        // annotations would make Quarkus bean scanning register them as
        // competing serialisers alongside the Quarkus server SPI versions.
        additionalBeans.produce(AdditionalBeanBuildItem.builder()
                .addBeanClasses(List.of(objectReader, objectWriter,
                        JjqValueServerMessageBodyReader.class.getName(),
                        JjqValueServerMessageBodyWriter.class.getName(),
                        JqValueParamConverterProvider.class.getName(),
                        JqBadRequestExceptionMapper.class.getName()))
                .setDefaultScope(SINGLETON)
                .setUnremovable()
                .build());
        if (replacement) {
            // The registration of the Quarkus REST Jackson providers: every
            // JSON entity, builtin so that user providers keep precedence.
            additionalReaders.produce(new MessageBodyReaderBuildItem.Builder(objectReader, Object.class.getName())
                    .setMediaTypeStrings(REPLACEMENT_MEDIA_TYPES)
                    .setBuiltin(true)
                    .setPriority(JjqProcessor.REPLACEMENT_READER_PRIORITY)
                    .setRuntimeType(RuntimeType.SERVER)
                    .build());
            additionalWriters.produce(new MessageBodyWriterBuildItem.Builder(objectWriter, Object.class.getName())
                    .setMediaTypeStrings(REPLACEMENT_MEDIA_TYPES)
                    .setBuiltin(true)
                    .setPriority(JjqProcessor.REPLACEMENT_WRITER_PRIORITY)
                    .setRuntimeType(RuntimeType.SERVER)
                    .build());
            for (String vertxJson : JjqProcessor.VERTX_JSON_TYPES) {
                additionalReaders.produce(new MessageBodyReaderBuildItem.Builder(
                        JjqVertxJsonServerMessageBodyReader.class.getName(), vertxJson)
                        .setMediaTypeStrings(REPLACEMENT_MEDIA_TYPES)
                        .setBuiltin(true)
                        .setPriority(JjqProcessor.REPLACEMENT_READER_PRIORITY)
                        .setRuntimeType(RuntimeType.SERVER)
                        .build());
                additionalWriters.produce(new MessageBodyWriterBuildItem.Builder(
                        JjqVertxJsonServerMessageBodyWriter.class.getName(), vertxJson)
                        .setMediaTypeStrings(REPLACEMENT_MEDIA_TYPES)
                        .setBuiltin(true)
                        .setPriority(JjqProcessor.REPLACEMENT_WRITER_PRIORITY)
                        .setRuntimeType(RuntimeType.SERVER)
                        .build());
            }
        } else {
            // Priority ordering in Quarkus REST mirrors Jakarta REST filters:
            // ResourceReaderComparator sorts ASCENDING (lower wins), whereas
            // ResourceWriterComparator sorts DESCENDING (higher wins). Placing
            // jjq ahead of Priorities.USER (5000) lets @JqMapped types win over
            // catch-all builtin JSON engines (JSON-B/Jackson) while keeping
            // builtin=true so explicit user @Providers still take precedence.
            additionalReaders.produce(new MessageBodyReaderBuildItem.Builder(objectReader, Object.class.getName())
                    .setMediaTypeStrings(List.of(JSON))
                    .setBuiltin(true)
                    .setPriority(Priorities.USER - 100)
                    .setRuntimeType(RuntimeType.SERVER)
                    .build());
            additionalWriters.produce(new MessageBodyWriterBuildItem.Builder(objectWriter, Object.class.getName())
                    .setMediaTypeStrings(List.of(JSON))
                    .setBuiltin(true)
                    .setPriority(Priorities.USER + 100)
                    .setRuntimeType(RuntimeType.SERVER)
                    .build());
        }
        additionalReaders.produce(new MessageBodyReaderBuildItem.Builder(
                JjqValueServerMessageBodyReader.class.getName(), JqValue.class.getName())
                .setMediaTypeStrings(List.of(JSON))
                .setBuiltin(true)
                .setPriority(Priorities.USER - 100)
                .setRuntimeType(RuntimeType.SERVER)
                .build());
        additionalWriters.produce(new MessageBodyWriterBuildItem.Builder(
                JjqValueServerMessageBodyWriter.class.getName(), JqValue.class.getName())
                .setMediaTypeStrings(List.of(JSON))
                .setBuiltin(true)
                .setPriority(Priorities.USER + 100)
                .setRuntimeType(RuntimeType.SERVER)
                .build());
        paramConverters.produce(new ParamConverterBuildItem(
                JqValueParamConverterProvider.class.getName(), Priorities.USER, true));
        // Scoped to JqBadRequestException only: request-driven rejections
        // render as 400 here, everything else keeps container defaults.
        exceptionMappers.produce(new ExceptionMapperBuildItem(
                JqBadRequestExceptionMapper.class.getName(),
                JqBadRequestException.class.getName(), Priorities.USER, true));
        // Engine-free problem rendering (issue #176): only when http-problem
        // is present and no JSON engine can serve it instead. The writer
        // class is named, never loaded, so engine-backed applications are
        // untouched.
        if (JjqProcessor.problemWriterWanted(curateOutcome.getApplicationModel().getDependencies())) {
            additionalBeans.produce(AdditionalBeanBuildItem.builder()
                    .addBeanClasses(List.of(
                            io.hyperfoil.tools.jjq.jakarta.JqProblemWriter.class.getName()))
                    .setDefaultScope(SINGLETON)
                    .setUnremovable()
                    .build());
            additionalWriters.produce(new MessageBodyWriterBuildItem.Builder(
                    io.hyperfoil.tools.jjq.jakarta.JqProblemWriter.class.getName(), HTTP_PROBLEM_CLASS)
                    .setMediaTypeStrings(List.of(PROBLEM_JSON))
                    .setBuiltin(true)
                    .setRuntimeType(RuntimeType.SERVER)
                    .build());
        }
    }

    @BuildStep
    void defaultJson(JjqBuildTimeConfig config, BuildProducer<ServerDefaultProducesHandlerBuildItem> handlers) {
        if (config.restReplacement()) {
            handlers.produce(ServerDefaultProducesHandlerBuildItem.json());
        }
    }

    @BuildStep
    void discoverServerEntities(JjqBuildTimeConfig config, CombinedIndexBuildItem combinedIndex,
            Optional<ResteasyReactiveResourceMethodEntriesBuildItem> resourceMethods,
            BuildProducer<JjqRestEntityBuildItem> entities) {
        if (!config.restReplacement() || resourceMethods.isEmpty()) {
            return;
        }
        IndexView index = combinedIndex.getIndex();
        for (ResteasyReactiveResourceMethodEntriesBuildItem.Entry entry : resourceMethods.get().getEntries()) {
            MethodInfo method = entry.getMethodInfo();
            ResourceMethod resource = entry.getResourceMethod();
            String verb = resource.getHttpMethod() == null ? "" : resource.getHttpMethod();
            String endpoint = entry.getBasicResourceClassInfo().getPath() + (resource.getPath() == null ? ""
                    : resource.getPath());
            Map<String, Type> bindings = JjqEntityTypes.bindings(index, entry.getActualClassInfo(),
                    method.declaringClass());
            MethodParameter[] parameters = resource.getParameters();
            if (JjqEntityTypes.jsonMedia(resource.getConsumes())) {
                for (int i = 0; i < parameters.length; i++) {
                    if (parameters[i].getParameterType() != ParameterType.BODY) {
                        continue;
                    }
                    entities.produce(parameters.length == method.parametersCount()
                            ? JjqRestEntityBuildItem.resolved(verb, endpoint, Direction.SERVER_REQUEST,
                                    JjqEntityTypes.resolve(method.parameterType(i), bindings))
                            : JjqRestEntityBuildItem.dynamic(verb, endpoint, Direction.SERVER_REQUEST,
                                    "transformed-signature"));
                }
            }
            if (!JjqEntityTypes.empty(method.returnType()) && JjqEntityTypes.jsonMedia(resource.getProduces())) {
                Type entity = JjqEntityTypes.unwrap(JjqEntityTypes.resolve(method.returnType(), bindings));
                entities.produce(entity != null
                        ? JjqRestEntityBuildItem.resolved(verb, endpoint, Direction.SERVER_RESPONSE, entity)
                        : JjqRestEntityBuildItem.dynamic(verb, endpoint, Direction.SERVER_RESPONSE,
                                "untyped-response"));
            }
        }
    }
}
