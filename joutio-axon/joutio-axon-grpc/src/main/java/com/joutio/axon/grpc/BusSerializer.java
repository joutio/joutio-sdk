package com.joutio.axon.grpc;

import org.axonframework.messaging.Message;
import org.axonframework.messaging.ResultMessage;
import org.axonframework.serialization.SerializedObject;
import org.axonframework.serialization.SerializedType;
import org.axonframework.serialization.json.JacksonSerializer;

/**
 * Sérialiseur des messages du bus gRPC, partagé par ses codecs, et lecture du JSON d'un payload sans le désérialiser.
 *
 * <p>Un message reçu d'un pair garde le payload tel qu'il a voyagé ({@code SerializedMessage} d'Axon) : le désérialiser
 * n'a lieu qu'à {@code getPayload()}. {@link #payloadJson(Message)} passe par {@link Message#serializePayload}, l'API
 * standard d'Axon : pour un payload reçu avec ce sérialiseur, Axon rend les octets reçus, sans les relire ni les
 * réécrire ; un payload local est sérialisé une fois. Le BFF relaie ainsi le record d'un service sans le lier.</p>
 *
 * <p>N'est jamais exposé comme {@code Serializer} Spring : il remplacerait le sérialiseur d'Axon (event store).</p>
 */
public final class BusSerializer {

    private static final String JSON_NULL = "null";

    private final JacksonSerializer serializer;

    public BusSerializer(JacksonSerializer serializer) {
        this.serializer = serializer;
    }

    public JacksonSerializer serializer() {
        return serializer;
    }

    /**
     * JSON du payload, {@code null} quand le message n'en porte pas (ressource pas encore écrite).
     *
     * @throws IllegalArgumentException pour un résultat en échec, qui n'a pas de payload
     */
    public String payloadJson(Message<?> message) {
        if (message instanceof ResultMessage<?> result && result.isExceptional()) {
            throw new IllegalArgumentException("An exceptional result has no payload", result.exceptionResult());
        }
        SerializedObject<String> json = message.serializePayload(serializer, String.class);
        return SerializedType.emptyType().equals(json.getType()) || JSON_NULL.equals(json.getData()) ? null
                : json.getData();
    }
}
