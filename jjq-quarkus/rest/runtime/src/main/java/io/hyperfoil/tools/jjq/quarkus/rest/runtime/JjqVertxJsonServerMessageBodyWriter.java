package io.hyperfoil.tools.jjq.quarkus.rest.runtime;

import java.lang.reflect.Type;

import org.jboss.resteasy.reactive.server.spi.ResteasyReactiveResourceInfo;
import org.jboss.resteasy.reactive.server.spi.ServerMessageBodyWriter;
import org.jboss.resteasy.reactive.server.spi.ServerRequestContext;

import io.hyperfoil.tools.jjq.quarkus.runtime.JjqVertxJsonMessageBodyReader;
import io.hyperfoil.tools.jjq.quarkus.runtime.JjqVertxJsonMessageBodyWriter;
import jakarta.ws.rs.core.MediaType;

/** Server side of {@link JjqVertxJsonMessageBodyWriter}. */
public class JjqVertxJsonServerMessageBodyWriter extends JjqVertxJsonMessageBodyWriter
        implements ServerMessageBodyWriter<Object> {

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, ResteasyReactiveResourceInfo resourceInfo,
            MediaType mediaType) {
        return JjqVertxJsonMessageBodyReader.vertxJson(type);
    }

    @Override
    public void writeResponse(Object value, Type genericType, ServerRequestContext context) {
        context.serverResponse().end(encode(value));
    }
}
