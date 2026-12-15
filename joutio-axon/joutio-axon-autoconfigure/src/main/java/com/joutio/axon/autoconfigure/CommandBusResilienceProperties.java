package com.joutio.axon.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Nouvel essai des commandes ({@code joutio.axon.command-bus.*}) : {@code maxRetries} (3) et {@code retryBackoff}
 * (100 ms, doublé à chaque essai), pour les seuls échecs passagers ({@link TransientCommandRetryScheduler}).
 */
@ConfigurationProperties(prefix = "joutio.axon.command-bus")
public record CommandBusResilienceProperties(Integer maxRetries, Duration retryBackoff) {

    public CommandBusResilienceProperties {
        maxRetries = maxRetries == null ? 3 : maxRetries;
        retryBackoff = retryBackoff == null ? Duration.ofMillis(100) : retryBackoff;
        if (maxRetries < 0) {
            throw new IllegalArgumentException("joutio.axon.command-bus.max-retries must be >= 0");
        }
    }
}
