package io.hyperfoil.tools.jjq.quarkus.client;

import java.util.Map;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import io.smallrye.mutiny.Uni;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

@Path("/")
@RegisterRestClient(configKey = "remote")
public interface RemoteApi {

    @GET
    @Path("elements")
    Uni<Map<String, Element>> elements();

    @GET
    @Path("shells")
    Uni<Map<String, int[]>> shells();

    @POST
    @Path("orders/{id}")
    Uni<String> place(String id, @QueryParam("q") String q, Order order);

    @GET
    @Path("malformed")
    Uni<Element> malformed();

    default Uni<String> placeDefault(Unbound unbound) {
        return place(unbound.id(), null, new Order(unbound.id(), 1));
    }

    record Unbound(String id) {
    }
}
