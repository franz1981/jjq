package io.hyperfoil.tools.jjq.quarkus.deployment;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.hyperfoil.tools.jjq.quarkus.test.PlainJackson;
import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

/** With the JSON-B server providers installed as well, replacement mode still binds through jjq. */
class JjqRestWithJsonbTest {

    @Path("/jsonb")
    public static class Resource {
        @POST
        public PlainJackson echo(PlainJackson value) {
            return value;
        }
    }

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .setForcedDependencies(List.of(
                    Dependency.of("io.quarkus", "quarkus-rest-jsonb", Version.getVersion()),
                    Dependency.of("io.quarkus", "quarkus-rest-jsonb-deployment", Version.getVersion())))
            .overrideConfigKey("quarkus.jjq.rest-replacement", "true")
            .withApplicationRoot(jar -> jar.addClasses(Resource.class, PlainJackson.class));

    @Test
    void jacksonRenameBindsThoughJsonbIsInstalled() {
        given().contentType("application/json").body("{\"display-name\":\"x\"}")
                .when().post("/jsonb")
                .then().statusCode(200).body("display-name", equalTo("x"));
    }
}
