package io.hyperfoil.tools.jjq.quarkus.client;

import jakarta.ws.rs.POST;

public interface TwoBodies {

    @POST
    void send(Order first, Order second);
}
