package com.joutio.axon.grpc.query;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.axonframework.messaging.responsetypes.InstanceResponseType;
import org.axonframework.messaging.responsetypes.ResponseType;

/**
 * Type de réponse « JSON brut » : le type de contrat attendu (ex. {@code Game}) sert à router vers le handler du
 * service propriétaire, qui sérialise sa réponse une fois ; le caller reçoit le JSON tel quel ({@link RawJson}) au
 * lieu du record désérialisé (ADR 0002, avenant du 2026-12-01, point 3).
 *
 * <p>Sérialisable sur le fil comme {@link RawOptionalResponseType} : le type de contrat voyage dans
 * {@code expectedResponseType}, et {@link #responseMessagePayloadType()} annonce {@link RawJson} pour que la réponse
 * locale porte déjà l'enveloppe brute.</p>
 */
public class RawJsonResponseType extends InstanceResponseType<RawJson> {

    @JsonCreator
    @SuppressWarnings("unchecked")
    public RawJsonResponseType(@JsonProperty("expectedResponseType") Class<?> contractType) {
        super((Class<RawJson>) (Class<?>) contractType);
    }

    /** Le record de contrat dont le JSON est relayé (ex. {@code Game}). */
    public Class<?> contractType() {
        return getExpectedResponseType();
    }

    @Override
    public RawJson convert(Object response) {
        return response == null ? null : new RawJson(response);
    }

    @Override
    public Class<RawJson> responseMessagePayloadType() {
        return RawJson.class;
    }

    @Override
    public ResponseType<?> forSerialization() {
        return this;
    }

    @Override
    public String toString() {
        return "RawJsonResponseType{" + contractType().getName() + "}";
    }
}
