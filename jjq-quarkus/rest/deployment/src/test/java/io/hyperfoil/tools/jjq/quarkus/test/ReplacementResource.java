package io.hyperfoil.tools.jjq.quarkus.test;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

import io.hyperfoil.tools.jjq.quarkus.test.other.ProtectedBase;
import io.vertx.core.json.JsonObject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NameBinding;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyWriter;
import jakarta.ws.rs.ext.Provider;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

/** Unannotated records served by jjq in replacement mode. */
@Path("/replacement")
public class ReplacementResource {

    public record ElementResponse(String name, int number, int group) {
    }

    public record ShellsResponse(int[] shells) {
    }

    public record Owned(String value) {
    }

    public record Rejecting(int x) {
        public Rejecting {
            throw new IllegalStateException("rejected");
        }
    }

    public static class Exposed extends ProtectedBase {
    }

    public static final class ShellsTable {
        private final java.util.Map<String, int[]> shells = new java.util.LinkedHashMap<>();

        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void put(String symbol, int[] value) {
            shells.put(symbol, value);
        }

        @com.fasterxml.jackson.annotation.JsonAnyGetter
        public java.util.Map<String, int[]> entries() {
            return shells;
        }
    }

    @POST
    @Path("table")
    public ShellsTable table(ShellsTable table) {
        table.put("seen", new int[] { table.entries().size() });
        return table;
    }

    @NameBinding
    @Target({ ElementType.METHOD, ElementType.TYPE })
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Intercepted {
    }

    @GET
    @Path("element")
    public ElementResponse element() {
        return new ElementResponse("Sodium", 11, 1);
    }

    @GET
    @Path("shells")
    public ShellsResponse shells() {
        return new ShellsResponse(new int[] { 2, 8, 1 });
    }

    @GET
    @Path("text")
    @Produces(MediaType.APPLICATION_JSON)
    public String text() {
        return "{\"raw\":true}";
    }

    @POST
    @Path("vendor")
    @Consumes("application/vnd.jjq+json")
    @Produces("application/vnd.jjq+json")
    public ElementResponse vendor(@QueryParam("group") int group, ElementResponse element) {
        return new ElementResponse(element.name(), element.number(), group);
    }

    @POST
    @Path("json")
    public JsonObject json(JsonObject object) {
        return object.put("seen", true);
    }

    @POST
    @Path("rejecting")
    public int rejecting(Rejecting rejecting) {
        return rejecting.x();
    }

    @GET
    @Path("exposed")
    public Exposed exposed() {
        return new Exposed();
    }

    @GET
    @Path("owned")
    public Owned owned() {
        return new Owned("x");
    }

    @GET
    @Path("intercepted")
    @Intercepted
    public ShellsResponse intercepted() {
        return new ShellsResponse(new int[] { 2 });
    }

    @Provider
    @Produces(MediaType.APPLICATION_JSON)
    public static class OwnedWriter implements MessageBodyWriter<Object> {

        @Override
        public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
            return type == Owned.class;
        }

        @Override
        public void writeTo(Object owned, Class<?> type, Type genericType, Annotation[] annotations,
                MediaType mediaType, MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream)
                throws IOException {
            entityStream.write("{\"owner\":\"application\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    @Provider
    @Intercepted
    public static class Marker implements WriterInterceptor {

        @Override
        public void aroundWriteTo(WriterInterceptorContext context) throws IOException {
            context.getHeaders().putSingle("X-Intercepted", "true");
            context.proceed();
        }
    }
}
