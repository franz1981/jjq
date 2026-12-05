package io.hyperfoil.tools.jjq.quarkus.deployment;

import java.util.List;

import io.hyperfoil.tools.jjq.quarkus.runtime.JjqBuildTimeConfig;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqJsonClientMessageBodyReader;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqJsonClientMessageBodyWriter;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.rest.client.reactive.spi.RegisteredRestClientBuildItem;
import io.quarkus.resteasy.reactive.spi.MessageBodyReaderBuildItem;
import io.quarkus.resteasy.reactive.spi.MessageBodyWriterBuildItem;
import jakarta.ws.rs.RuntimeType;

/**
 * REST client side of {@code quarkus.jjq.rest-replacement}: the JSON
 * reader and writer the Jackson client extension would register, and the
 * entities of the registered client interfaces.
 */
public class JjqRestClientProcessor {

    private static final List<String> READ_MEDIA_TYPES = List.of("application/json", "application/x-ndjson",
            "application/stream+json");
    private static final List<String> WRITE_MEDIA_TYPES = List.of("application/json");

    // By name: Vert.x is not on the classpath of an application without REST.
    private static final String VERTX_JSON_READER = "io.hyperfoil.tools.jjq.quarkus.runtime.JjqVertxJsonMessageBodyReader";
    private static final String VERTX_JSON_WRITER = "io.hyperfoil.tools.jjq.quarkus.runtime.JjqVertxJsonMessageBodyWriter";

    @BuildStep
    void registerClientProviders(Capabilities capabilities, JjqBuildTimeConfig config,
            BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<MessageBodyReaderBuildItem> readers,
            BuildProducer<MessageBodyWriterBuildItem> writers) {
        if (!config.restReplacement() || capabilities.isMissing(Capability.REST_CLIENT_REACTIVE)) {
            return;
        }
        additionalBeans.produce(AdditionalBeanBuildItem.builder()
                .addBeanClass(JjqJsonClientMessageBodyReader.class.getName())
                .addBeanClass(JjqJsonClientMessageBodyWriter.class.getName())
                .setUnremovable()
                .build());
        register(readers, writers, JjqJsonClientMessageBodyReader.class.getName(),
                JjqJsonClientMessageBodyWriter.class.getName(), Object.class.getName());
        for (String vertxJson : JjqProcessor.VERTX_JSON_TYPES) {
            register(readers, writers, VERTX_JSON_READER, VERTX_JSON_WRITER, vertxJson);
        }
    }

    private static void register(BuildProducer<MessageBodyReaderBuildItem> readers,
            BuildProducer<MessageBodyWriterBuildItem> writers, String reader, String writer, String entityType) {
        readers.produce(new MessageBodyReaderBuildItem.Builder(reader, entityType)
                .setMediaTypeStrings(READ_MEDIA_TYPES)
                .setBuiltin(true)
                .setPriority(JjqProcessor.REPLACEMENT_READER_PRIORITY)
                .setRuntimeType(RuntimeType.CLIENT)
                .build());
        writers.produce(new MessageBodyWriterBuildItem.Builder(writer, entityType)
                .setMediaTypeStrings(WRITE_MEDIA_TYPES)
                .setBuiltin(true)
                .setPriority(JjqProcessor.REPLACEMENT_WRITER_PRIORITY)
                .setRuntimeType(RuntimeType.CLIENT)
                .build());
    }

    @BuildStep
    void discoverClientEntities(JjqBuildTimeConfig config, CombinedIndexBuildItem combinedIndex,
            List<RegisteredRestClientBuildItem> clients, BuildProducer<JjqRestEntityBuildItem> entities) {
        if (!config.restReplacement()) {
            return;
        }
        for (RegisteredRestClientBuildItem client : clients) {
            for (JjqRestEntityBuildItem entity : JjqClientEntityDiscovery.discover(combinedIndex.getIndex(),
                    client.getClassInfo())) {
                entities.produce(entity);
            }
        }
    }
}
