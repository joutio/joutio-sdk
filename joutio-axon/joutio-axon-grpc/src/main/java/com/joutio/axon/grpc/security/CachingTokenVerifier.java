package com.joutio.axon.grpc.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Garde les jetons déjà acceptés jusqu'à leur expiration : un pair réutilise le même jeton M2M pour tous ses appels
 * pendant sa validité, et la vérification de signature n'est faite qu'une fois par jeton et par pod.
 *
 * <p>Un jeton refusé n'est jamais gardé. Les jetons échus sont purgés à chaque nouvelle vérification : le cache ne
 * contient que les jetons en cours des pairs (un ou deux par pair).</p>
 */
public final class CachingTokenVerifier implements TokenVerifier {

    private final TokenVerifier delegate;
    private final Clock clock;
    private final Map<String, Instant> accepted = new ConcurrentHashMap<>();

    public CachingTokenVerifier(TokenVerifier delegate, Clock clock) {
        this.delegate = delegate;
        this.clock = clock;
    }

    @Override
    public Instant verify(String token) {
        Instant now = clock.instant();
        Instant expiry = accepted.get(token);
        if (expiry != null && now.isBefore(expiry)) {
            return expiry;
        }
        Instant verifiedExpiry = delegate.verify(token);
        accepted.values().removeIf(knownExpiry -> !now.isBefore(knownExpiry));
        if (verifiedExpiry != null && now.isBefore(verifiedExpiry)) {
            accepted.put(token, verifiedExpiry);
        }
        return verifiedExpiry;
    }
}
