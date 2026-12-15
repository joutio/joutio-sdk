package com.joutio.axon.grpc.membership;

import com.joutio.axon.grpc.GrpcEndpoint;

import java.time.Instant;
import java.util.Set;

/**
 * Membre du bus tel que le voit le pod local.
 *
 * @param reachable faux pour un pair dont la dernière lecture des capacités a échoué et qui garde ses dernières
 *                  capacités connues ({@code retention}) : il reste dans l'anneau des commandes, mais une requête
 *                  lui préfère un pair joignable
 * @param seenAt    dernière lecture réussie de ses capacités (instant de la lecture locale pour le pod lui-même)
 */
public record Member(GrpcEndpoint endpoint,
                     String clientId,
                     String componentName,
                     boolean local,
                     boolean reachable,
                     int loadFactor,
                     Set<String> commandNames,
                     Set<String> queryNames,
                     Instant seenAt) {

    public Member {
        commandNames = Set.copyOf(commandNames);
        queryNames = Set.copyOf(queryNames);
    }

    /** Même membre, mêmes capacités ; ni l'instant de lecture ni la joignabilité ne comptent. */
    boolean sameCapabilities(Member other) {
        return endpoint.equals(other.endpoint)
                && clientId.equals(other.clientId)
                && componentName.equals(other.componentName)
                && local == other.local
                && loadFactor == other.loadFactor
                && commandNames.equals(other.commandNames)
                && queryNames.equals(other.queryNames);
    }

    /** Ce membre gardé sur ses dernières capacités connues, sa lecture ayant échoué. */
    Member unreachable() {
        return new Member(endpoint, clientId, componentName, local, false, loadFactor, commandNames, queryNames,
                seenAt);
    }
}
