package io.hyperfoil.tools.jjq.quarkus.client;

import com.fasterxml.jackson.annotation.JsonProperty;

public record Order(@JsonProperty("item_name") String item, int count) {
}
