package com.joutio.axon.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Bus gRPC entre pods ({@code joutio.axon.grpc.*}).
 *
 * @param port                  port du serveur gRPC du pod (8124), publié en port nommé {@code grpc}
 * @param clientId              nom du membre ; défaut {@code HOSTNAME} (nom du pod), sinon
 *                              {@code <application>@<hôte>:<port>}
 * @param membershipRefresh     intervalle de relecture des capacités des pairs (30 s), en plus de chaque changement
 *                              de découverte
 * @param capabilitiesTimeout   délai d'un appel {@code Capabilities} (3 s)
 * @param capabilitiesRetention durée pendant laquelle un pair encore découvert mais illisible garde ses
 *                              dernières capacités (2 min)
 * @param shutdownGrace         délai laissé aux appels en cours à l'arrêt (10 s)
 * @param queryTimeout          délai d'une requête envoyée à un pair, et de l'ouverture d'un abonnement (10 s) ;
 *                              porté par l'instruction {@code TIMEOUT} et la deadline gRPC
 * @param commandTimeout        délai d'une commande envoyée à un pair (10 s), porté de la même façon
 * @param loadFactor            charge du pod dans l'anneau des commandes (100) : part relative des agrégats qu'il
 *                              reçoit face aux autres répliques
 * @param keepAlive             intervalle des pings HTTP/2 d'un appel ouvert (30 s), des deux côtés : un pair
 *                              disparu sans fermer sa connexion est détecté et ses abonnements fermés
 */
@ConfigurationProperties(prefix = "joutio.axon.grpc")
public record AxonGrpcProperties(Integer port,
                                 String clientId,
                                 Duration membershipRefresh,
                                 Duration capabilitiesTimeout,
                                 Duration capabilitiesRetention,
                                 Duration shutdownGrace,
                                 Duration queryTimeout,
                                 Duration commandTimeout,
                                 Integer loadFactor,
                                 Duration keepAlive) {

    public static final int DEFAULT_PORT = 8124;

    public AxonGrpcProperties {
        port = port == null ? DEFAULT_PORT : port;
        membershipRefresh = membershipRefresh == null ? Duration.ofSeconds(30) : membershipRefresh;
        capabilitiesTimeout = capabilitiesTimeout == null ? Duration.ofSeconds(3) : capabilitiesTimeout;
        capabilitiesRetention = capabilitiesRetention == null ? Duration.ofMinutes(2) : capabilitiesRetention;
        shutdownGrace = shutdownGrace == null ? Duration.ofSeconds(10) : shutdownGrace;
        queryTimeout = queryTimeout == null ? Duration.ofSeconds(10) : queryTimeout;
        commandTimeout = commandTimeout == null ? Duration.ofSeconds(10) : commandTimeout;
        loadFactor = loadFactor == null ? 100 : loadFactor;
        keepAlive = keepAlive == null ? Duration.ofSeconds(30) : keepAlive;
    }
}
