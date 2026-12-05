package io.hyperfoil.tools.jjq.quarkus.deployment;

import org.jboss.jandex.Type;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * One JSON entity of a REST endpoint, as the framework will hand it to a
 * jjq provider: produced for server resource methods and REST client
 * methods, consumed to generate the endpoint bindings.
 */
public final class JjqRestEntityBuildItem extends MultiBuildItem {

    public enum Direction {
        SERVER_REQUEST(true),
        SERVER_RESPONSE(false),
        CLIENT_REQUEST(false),
        CLIENT_RESPONSE(true);

        private final boolean read;

        Direction(boolean read) {
            this.read = read;
        }

        /** Whether jjq decodes this entity (otherwise it encodes it). */
        public boolean read() {
            return read;
        }
    }

    private final String httpMethod;
    private final String endpoint;
    private final Direction direction;
    private final Type type;
    private final String reason;

    private JjqRestEntityBuildItem(String httpMethod, String endpoint, Direction direction, Type type,
            String reason) {
        this.httpMethod = httpMethod;
        this.endpoint = endpoint;
        this.direction = direction;
        this.type = type;
        this.reason = reason;
    }

    /**
     * @param endpoint the resource path on the server, the declaring
     *                 interface and method on the client
     * @param type the entity type, with type variables resolved against the
     *             concrete resource class or client interface and wrappers removed
     */
    public static JjqRestEntityBuildItem resolved(String httpMethod, String endpoint, Direction direction,
            Type type) {
        return new JjqRestEntityBuildItem(httpMethod, endpoint, direction, type, null);
    }

    /** An entity only known at I/O time: bound from the type its provider receives. */
    public static JjqRestEntityBuildItem dynamic(String httpMethod, String endpoint, Direction direction,
            String reason) {
        return new JjqRestEntityBuildItem(httpMethod, endpoint, direction, null, reason);
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public Direction getDirection() {
        return direction;
    }

    /** @return the resolved entity type, or null for a dynamic entity */
    public Type getType() {
        return type;
    }

    public boolean isDynamic() {
        return type == null;
    }

    /** @return why the entity is dynamic, or null */
    public String getReason() {
        return reason;
    }
}
