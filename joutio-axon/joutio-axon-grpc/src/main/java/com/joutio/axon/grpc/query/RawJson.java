package com.joutio.axon.grpc.query;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

import java.io.IOException;
import java.util.Objects;

/**
 * Réponse ou mise à jour de requête gardée en JSON brut : le BFF la relaie telle quelle en REST et en STOMP sans la
 * lier à un record de domaine (ADR 0002, avenant du 2026-12-01, point 3).
 *
 * <p>Côté pod fournisseur, {@link RawJsonResponseType#convert(Object)} enveloppe l'objet du handler ; le codec le
 * sérialise une fois sur le fil. Côté appelant, le codec la crée avec le JSON reçu, sans désérialisation ; Jackson
 * écrit ce JSON tel quel dans une réponse REST ou une trame STOMP.</p>
 */
@JsonSerialize(using = RawJson.Serializer.class)
public final class RawJson {

    private final Object source;
    private final String json;

    /** JSON reçu du pair. */
    public RawJson(String json) {
        this.source = null;
        this.json = json;
    }

    /** Objet du handler d'un pod fournisseur, pas encore sérialisé. */
    RawJson(Object source) {
        this.source = source;
        this.json = null;
    }

    /** JSON brut ; {@code null} tant que l'objet fournisseur n'a pas été sérialisé. */
    public String json() {
        return json;
    }

    Object source() {
        return source;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RawJson raw && Objects.equals(json, raw.json);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(json);
    }

    @Override
    public String toString() {
        return json == null ? "RawJson{null}" : json;
    }

    public static final class Serializer extends JsonSerializer<RawJson> {
        @Override
        public void serialize(RawJson value, JsonGenerator generator, SerializerProvider provider) throws IOException {
            if (value == null || value.json == null) {
                generator.writeNull();
            } else {
                generator.writeRawValue(value.json);
            }
        }
    }
}
