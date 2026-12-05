package io.hyperfoil.tools.jjq.quarkus.deployment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jboss.jandex.Index;
import org.junit.jupiter.api.Test;

import io.hyperfoil.tools.jjq.quarkus.client.Fetcher;
import io.hyperfoil.tools.jjq.quarkus.client.Order;
import io.hyperfoil.tools.jjq.quarkus.client.RemoteApi;
import io.hyperfoil.tools.jjq.quarkus.client.Renamed;
import io.hyperfoil.tools.jjq.quarkus.client.RenamedApi;
import io.hyperfoil.tools.jjq.quarkus.client.TwoBodies;
import io.hyperfoil.tools.jjq.quarkus.deployment.JjqRestEntityBuildItem.Direction;

class JjqClientEntityDiscoveryTest {

    private static List<JjqRestEntityBuildItem> discover(Class<?> client) throws IOException {
        Index index = Index.of(RemoteApi.class, RenamedApi.class, Fetcher.class, TwoBodies.class);
        return JjqClientEntityDiscovery.discover(index, index.getClassByName(client));
    }

    private static Set<String> types(List<JjqRestEntityBuildItem> entities, Direction direction) {
        return entities.stream().filter(e -> e.getDirection() == direction)
                .map(e -> e.isDynamic() ? "dynamic" : e.getType().toString())
                .collect(Collectors.toSet());
    }

    @Test
    void pathAndQueryParametersAreNotTheEntityAndDefaultMethodsHaveNone() throws IOException {
        assertEquals(Set.of(Order.class.getName(), "io.vertx.core.json.JsonArray"),
                types(discover(RemoteApi.class), Direction.CLIENT_REQUEST));
    }

    @Test
    void inheritedGenericResponseResolvesAgainstTheClient() throws IOException {
        assertEquals(Set.of(Renamed.class.getName()), types(discover(RenamedApi.class), Direction.CLIENT_RESPONSE));
    }

    @Test
    void twoEntityCandidatesAreDynamic() throws IOException {
        List<JjqRestEntityBuildItem> entities = discover(TwoBodies.class);
        assertEquals(Set.of("dynamic"), types(entities, Direction.CLIENT_REQUEST));
        assertTrue(EndpointReport.entityReportEntries(entities).stream()
                .anyMatch(e -> e.verdict() == EndpointReport.Verdict.DYNAMIC));
    }
}
