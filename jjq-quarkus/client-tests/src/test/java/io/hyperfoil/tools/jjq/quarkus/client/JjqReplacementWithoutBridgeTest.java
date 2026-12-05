package io.hyperfoil.tools.jjq.quarkus.client;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

class JjqReplacementWithoutBridgeTest {

    @RegisterExtension
    static final QuarkusExtensionTest TEST = new QuarkusExtensionTest()
            .overrideConfigKey("quarkus.jjq.rest-replacement", "true")
            .withEmptyApplication()
            .assertException(throwable -> {
                StringBuilder messages = new StringBuilder();
                for (Throwable t = throwable; t != null; t = t.getCause()) {
                    messages.append(t.getMessage()).append('\n');
                }
                assertTrue(messages.toString().contains("io.hyperfoil.tools:jjq-mapper-jackson"),
                        messages.toString());
                assertTrue(messages.toString().contains("quarkus.jjq.rest-replacement"), messages.toString());
            });

    @Test
    void replacementWithoutTheJacksonBridgeFailsTheBuild() {
        fail("The build should have failed: replacement mode needs jjq-mapper-jackson");
    }
}
