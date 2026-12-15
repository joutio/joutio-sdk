package com.joutio.axon.grpc.security;

import java.time.Instant;

/** Vérifie le jeton porteur d'un appel entrant ; lève une exception s'il est refusé. */
@FunctionalInterface
public interface TokenVerifier {

    /**
     * @return l'expiration du jeton accepté, {@code null} s'il n'en déclare pas (il n'est alors jamais gardé en
     * cache par {@link CachingTokenVerifier})
     */
    Instant verify(String token);
}
