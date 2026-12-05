package io.hyperfoil.tools.jjq.quarkus.deployment;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.logging.LogRecord;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.MappingProfile;
import io.hyperfoil.tools.jjq.quarkus.test.ReplacementResource;
import io.hyperfoil.tools.jjq.quarkus.test.ReplacementResource.ElementResponse;
import io.hyperfoil.tools.jjq.quarkus.test.ReplacementResource.ShellsResponse;
import io.hyperfoil.tools.jjq.quarkus.test.other.ProtectedBase;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;

/**
 * {@code quarkus.jjq.rest-replacement=true}: jjq serves the JSON entities
 * of a model without jjq annotations, with the provider selection of the
 * Quarkus REST Jackson extension.
 */
class JjqRestReplacementTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .overrideConfigKey("quarkus.jjq.rest-replacement", "true")
            .withApplicationRoot(jar -> jar.addClasses(ReplacementResource.class,
                    ElementResponse.class, ShellsResponse.class, ReplacementResource.Owned.class,
                    ReplacementResource.Intercepted.class, ReplacementResource.OwnedWriter.class,
                    ReplacementResource.Marker.class, ReplacementResource.Rejecting.class,
                    ReplacementResource.Exposed.class, ProtectedBase.class,
                    ReplacementResource.ShellsTable.class))
            .setLogRecordPredicate(record -> record.getMessage() != null && record.getMessage().contains("jjq:"))
            .assertLogRecords(records -> {
                List<String> messages = records.stream().map(LogRecord::getMessage).toList();
                assertTrue(messages.stream().anyMatch(m -> m.contains("JSON entities")), messages.toString());
                assertTrue(messages.stream().noneMatch(m -> m.contains("declined")), messages.toString());
            });

    @Inject
    JqMapper mapper;

    @Test
    void unannotatedRecordsAreJsonByDefaultThroughGeneratedWriters() {
        given().when().get("/replacement/element")
                .then().statusCode(200).contentType(ContentType.JSON)
                .body("name", equalTo("Sodium")).body("number", equalTo(11)).body("group", equalTo(1));
        given().when().get("/replacement/shells")
                .then().statusCode(200).contentType(ContentType.JSON)
                .body("shells", contains(2, 8, 1));
        assertEquals(MappingProfile.QUARKUS_JACKSON_3, mapper.profile());
        assertEquals(JjqEndpointBindingsProcessor.directWriterClassNameFor(ElementResponse.class.getName()),
                mapper.directWriterFor(ElementResponse.class).getClass().getName());
        assertEquals(JjqEndpointBindingsProcessor.directWriterClassNameFor(ShellsResponse.class.getName()),
                mapper.directWriterFor(ShellsResponse.class).getClass().getName());
    }

    @Test
    void undeclaredProducesIsJsonOnly() {
        given().accept(ContentType.TEXT).when().get("/replacement/element").then().statusCode(406);
    }

    @Test
    void stringEntityIsWrittenRaw() {
        given().when().get("/replacement/text")
                .then().statusCode(200).body(equalTo("{\"raw\":true}"));
    }

    @Test
    void vendorJsonBodyIsBoundNextToAQueryParameter() {
        given().contentType("application/vnd.jjq+json").body("{\"name\":\"Neon\",\"number\":10,\"group\":0}")
                .when().post("/replacement/vendor?group=18")
                .then().statusCode(200).contentType("application/vnd.jjq+json")
                .body("name", equalTo("Neon")).body("group", equalTo(18));
        assertEquals(JjqProcessor.directReaderClassNameFor(ElementResponse.class.getName()),
                mapper.directReaderFor(ElementResponse.class).getClass().getName());
    }

    @Test
    void applicationProviderKeepsPrecedence() {
        given().when().get("/replacement/owned")
                .then().statusCode(200).body("owner", equalTo("application"));
    }

    @Test
    void writerInterceptorPathWritesTheSameEntity() {
        given().when().get("/replacement/intercepted")
                .then().statusCode(200).header("X-Intercepted", "true").body("shells", contains(2));
    }

    @Test
    void vertxJsonEntitiesKeepTheirOwnEncoding() {
        given().contentType(ContentType.JSON).body("{\"hello\":3}")
                .when().post("/replacement/json")
                .then().statusCode(200).body("hello", equalTo(3)).body("seen", equalTo(true));
    }

    @Test
    void bodyLargerThanThePooledInputIsBoundWhole() {
        String name = "n".repeat(5000);
        given().contentType("application/vnd.jjq+json").body("{\"name\":\"" + name + "\",\"number\":1,\"group\":1}")
                .when().post("/replacement/vendor?group=2")
                .then().statusCode(200).body("name", equalTo(name));
    }

    @Test
    void constructorFailureIsABadRequest() {
        given().contentType(ContentType.JSON).body("{\"x\":1}")
                .when().post("/replacement/rejecting")
                .then().statusCode(400);
    }

    @Test
    void tableIsReadAndWrittenThroughItsGeneratedAnyMembers() {
        given().contentType(ContentType.JSON).body("{\"Na\":[2,8,1],\"H\":[1]}")
                .when().post("/replacement/table")
                .then().statusCode(200).body("Na", contains(2, 8, 1)).body("H", contains(1))
                .body("seen", contains(2));
        assertEquals(JjqProcessor.directReaderClassNameFor(ReplacementResource.ShellsTable.class.getName()),
                mapper.directReaderFor(ReplacementResource.ShellsTable.class).getClass().getName());
        assertEquals(JjqEndpointBindingsProcessor.directWriterClassNameFor(
                ReplacementResource.ShellsTable.class.getName()),
                mapper.directWriterFor(ReplacementResource.ShellsTable.class).getClass().getName());
    }

    @Test
    void memberTheGeneratedWriterCannotAccessIsWrittenByTheMapper() {
        given().when().get("/replacement/exposed")
                .then().statusCode(200).body("secret", equalTo("s"));
        assertNull(mapper.directWriterFor(ReplacementResource.Exposed.class));
    }

    @Test
    void malformedRequestIsABadRequest() {
        given().contentType("application/vnd.jjq+json").body("{\"name\":")
                .when().post("/replacement/vendor")
                .then().statusCode(400);
    }
}
