package com.joutio.axon.grpc.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CachingTokenVerifierTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    private final AtomicInteger verifications = new AtomicInteger();
    private final MutableClock clock = new MutableClock(NOW);

    @Test
    void verifies_a_token_once_until_it_expires() {
        CachingTokenVerifier verifier = new CachingTokenVerifier(expiringIn(Duration.ofMinutes(5)), clock);

        verifier.verify("m2m");
        verifier.verify("m2m");
        assertThat(verifications).hasValue(1);

        clock.advance(Duration.ofMinutes(5));
        verifier.verify("m2m");
        assertThat(verifications).hasValue(2);
    }

    @Test
    void never_caches_a_refused_token() {
        CachingTokenVerifier verifier = new CachingTokenVerifier(token -> {
            verifications.incrementAndGet();
            throw new IllegalArgumentException("not an M2M token");
        }, clock);

        assertThatThrownBy(() -> verifier.verify("player")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> verifier.verify("player")).isInstanceOf(IllegalArgumentException.class);
        assertThat(verifications).hasValue(2);
    }

    @Test
    void never_caches_a_token_without_expiry() {
        CachingTokenVerifier verifier = new CachingTokenVerifier(token -> {
            verifications.incrementAndGet();
            return null;
        }, clock);

        verifier.verify("m2m");
        verifier.verify("m2m");
        assertThat(verifications).hasValue(2);
    }

    private TokenVerifier expiringIn(Duration validity) {
        return token -> {
            verifications.incrementAndGet();
            return clock.instant().plus(validity);
        };
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
