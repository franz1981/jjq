package io.hyperfoil.tools.jjq.quarkus.test.other;

import com.fasterxml.jackson.annotation.JsonProperty;

public class ProtectedBase {

    @JsonProperty("secret")
    protected String secret = "s";
}
