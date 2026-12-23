package com.joutio.axon.grpc;

import org.axonframework.serialization.json.JacksonSerializer;

/**
 * Sérialiseur des messages du bus gRPC, partagé par ses codecs. Un message reçu d'un pair garde le payload tel qu'il a
 * voyagé ({@code SerializedMessage} d'Axon) : il n'est désérialisé qu'à {@code getPayload()}.
 *
 * <p>N'est jamais exposé comme {@code Serializer} Spring : il remplacerait le sérialiseur d'Axon (event store).</p>
 */
public final class BusSerializer {

    private final JacksonSerializer serializer;

    public BusSerializer(JacksonSerializer serializer) {
        this.serializer = serializer;
    }

    public JacksonSerializer serializer() {
        return serializer;
    }
}
