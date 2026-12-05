package io.hyperfoil.tools.jjq.quarkus.client;

import com.fasterxml.jackson.annotation.JsonProperty;

public record Renamed(@JsonProperty("wire_name") String name) {
}
