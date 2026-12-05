package io.hyperfoil.tools.jjq.quarkus.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.resteasy.reactive.ClientWebApplicationException;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.sun.net.httpserver.HttpServer;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;

/**
 * An application with the REST client and without {@code quarkus-rest}:
 * jjq is the client's JSON provider and binds the client entities through
 * codecs generated from the client interfaces.
 */
class JjqClientReplacementTest {

    private static final int REMOTE_PORT = remotePort();

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .setForcedDependencies(List.of(Dependency.of("io.hyperfoil.tools", "jjq-mapper-jackson",
                    System.getProperty("jjq.version"))))
            .overrideConfigKey("quarkus.jjq.rest-replacement", "true")
            .overrideConfigKey("quarkus.rest-client.remote.url",
                    "http://127.0.0.1:" + REMOTE_PORT)
            .withApplicationRoot(jar -> jar.addClasses(RemoteApi.class, RemoteApi.Unbound.class, RenamedApi.class,
                    Fetcher.class, Element.class, Order.class, SymbolTable.class, ElementTable.class,
                    ShellsTable.class))
            .addAdditionalDependency(ShrinkWrap.create(JavaArchive.class).addClass(Renamed.class));

    @Inject
    @RestClient
    RemoteApi remote;

    @Inject
    @RestClient
    RenamedApi renamed;

    @Inject
    JqMapper mapper;

    @Test
    void readsTypedMapsThroughTheGeneratedElementReader() {
        assertEquals(Map.of("H", new Element("Hydrogen", 1, 1)), remote.elements().await().indefinitely());
        assertArrayEquals(new int[] { 2, 8, 1 }, remote.shells().await().indefinitely().get("Na"));
        assertEquals(Element.class.getName() + "_DirectReader",
                mapper.directReaderFor(Element.class).getClass().getName());
    }

    @Test
    void readsTablesThroughTheirGeneratedAnySetterReaders() {
        ElementTable elements = remote.elementTable().await().indefinitely();
        assertEquals(new Element("Hydrogen", 1, 1), elements.get("H"));
        assertNull(elements.get("Xx"));
        ShellsTable shells = remote.shellsTable().await().indefinitely();
        assertArrayEquals(new int[] { 2, 8, 1 }, shells.get("Na"));
        assertArrayEquals(new int[] { 1 }, shells.get("H"));
        assertEquals(ElementTable.class.getName() + "_DirectReader",
                mapper.directReaderFor(ElementTable.class).getClass().getName());
        assertEquals(ShellsTable.class.getName() + "_DirectReader",
                mapper.directReaderFor(ShellsTable.class).getClass().getName());
    }

    @Test
    void writesTheSingleEntityOfAMethodWithPathAndQueryParameters() {
        String posted = remote.place("7", "fast", new Order("tea", 2)).await().indefinitely();
        assertTrue(Set.of("/orders/7?q=fast {\"item_name\":\"tea\",\"count\":2}",
                "/orders/7?q=fast {\"count\":2,\"item_name\":\"tea\"}").contains(posted), posted);
        assertEquals(Order.class.getName() + "_DirectWriter",
                mapper.directWriterFor(Order.class).getClass().getName());
        assertNull(mapper.directWriterFor(RemoteApi.Unbound.class));
    }

    @Test
    void bindsTheDependencyTypeOfAnInheritedGenericMethod() {
        assertEquals(new Renamed("x"), renamed.fetch().await().indefinitely());
        assertNotNull(mapper.directReaderFor(Renamed.class));
    }

    @Test
    void vertxJsonEntitiesKeepTheirOwnEncoding() {
        assertEquals(new JsonObject().put("hello", 3), remote.object().await().indefinitely());
        assertEquals("/objects [1,\"two\"]", remote.send(new JsonArray().add(1).add("two")).await().indefinitely());
    }

    @Test
    void malformedResponseIsAClientWebApplicationException() {
        assertThrows(ClientWebApplicationException.class, () -> remote.malformed().await().indefinitely());
    }

    @Test
    void serverProvidersAreNotPartOfTheApplication() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName(
                "io.hyperfoil.tools.jjq.quarkus.rest.runtime.JjqJsonServerMessageBodyWriter", false,
                Thread.currentThread().getContextClassLoader()));
    }

    /** One remote per JVM: the test class is loaded once by JUnit and once by Quarkus. */
    private static int remotePort() {
        String started = System.getProperty("jjq.test.remote.port");
        if (started != null) {
            return Integer.parseInt(started);
        }
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            Map<String, String> bodies = Map.of(
                    "/elements", "{\"H\":{\"name\":\"Hydrogen\",\"number\":1,\"group\":1}}",
                    "/shells", "{\"H\":[1],\"Na\":[2,8,1]}",
                    "/renamed", "{\"wire_name\":\"x\"}",
                    "/object", "{\"hello\":3}",
                    "/malformed", "{\"name\":");
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                if (exchange.getRequestMethod().equals("POST")) {
                    byte[] posted = (exchange.getRequestURI() + " "
                            + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))
                            .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "text/plain");
                    exchange.sendResponseHeaders(200, posted.length);
                    exchange.getResponseBody().write(posted);
                } else {
                    byte[] body = bodies.get(path).getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
                exchange.close();
            });
            server.start();
            System.setProperty("jjq.test.remote.port", Integer.toString(server.getAddress().getPort()));
            return server.getAddress().getPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
