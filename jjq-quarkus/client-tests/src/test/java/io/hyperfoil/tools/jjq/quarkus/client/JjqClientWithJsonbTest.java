package io.hyperfoil.tools.jjq.quarkus.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.sun.net.httpserver.HttpServer;

import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;

/** With the JSON-B client providers installed as well, replacement mode still binds through jjq. */
class JjqClientWithJsonbTest {

    private static final int REMOTE_PORT = remotePort();

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .setForcedDependencies(List.of(
                    Dependency.of("io.hyperfoil.tools", "jjq-mapper-jackson", System.getProperty("jjq.version")),
                    Dependency.of("io.quarkus", "quarkus-rest-client-jsonb", Version.getVersion()),
                    Dependency.of("io.quarkus", "quarkus-rest-client-jsonb-deployment", Version.getVersion())))
            .overrideConfigKey("quarkus.jjq.rest-replacement", "true")
            .overrideConfigKey("quarkus.rest-client.remote.url", "http://127.0.0.1:" + REMOTE_PORT)
            .withApplicationRoot(jar -> jar.addClasses(RenamedApi.class, Fetcher.class, Renamed.class));

    @Inject
    @RestClient
    RenamedApi renamed;

    @Test
    void jacksonRenameBindsThoughJsonbIsInstalled() {
        assertEquals(new Renamed("x"), renamed.fetch().await().indefinitely());
    }

    private static int remotePort() {
        String started = System.getProperty("jjq.test.jsonb.remote.port");
        if (started != null) {
            return Integer.parseInt(started);
        }
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                byte[] body = "{\"wire_name\":\"x\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            System.setProperty("jjq.test.jsonb.remote.port", Integer.toString(server.getAddress().getPort()));
            return server.getAddress().getPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
