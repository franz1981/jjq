package io.hyperfoil.tools.jjq.quarkus.client;

import io.smallrye.mutiny.Uni;
import jakarta.ws.rs.GET;

public interface Fetcher<T> {

    @GET
    Uni<T> fetch();
}
