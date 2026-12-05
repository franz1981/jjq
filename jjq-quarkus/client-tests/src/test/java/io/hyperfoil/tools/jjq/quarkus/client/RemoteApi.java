package io.hyperfoil.tools.jjq.quarkus.client;

import java.util.Map;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import io.smallrye.mutiny.Uni;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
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

    @GET
    @Path("elements")
    Uni<ElementTable> elementTable();

    @GET
    @Path("shells")
    Uni<ShellsTable> shellsTable();

    @POST
    @Path("orders/{id}")
    Uni<String> place(String id, @QueryParam("q") String q, Order order);

    @GET
    @Path("object")
    Uni<JsonObject> object();

    @POST
    @Path("objects")
    Uni<String> send(JsonArray array);

    @GET
    @Path("malformed")
    Uni<Element> malformed();

    default Uni<String> placeDefault(Unbound unbound) {
        return place(unbound.id(), null, new Order(unbound.id(), 1));
    }

    record Unbound(String id) {
    }
}
