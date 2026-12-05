package io.hyperfoil.tools.jjq.quarkus.client;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import jakarta.ws.rs.Path;

@Path("/renamed")
@RegisterRestClient(configKey = "remote")
public interface RenamedApi extends Fetcher<Renamed> {
}
