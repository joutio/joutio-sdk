package com.joutio.axon.grpc.query;

import com.joutio.axon.grpc.membership.Topology;
import org.axonframework.messaging.responsetypes.ResponseTypes;
import org.axonframework.queryhandling.GenericSubscriptionQueryMessage;
import org.axonframework.queryhandling.QueryBus;
import org.axonframework.queryhandling.QueryExecutionException;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class DistributedSubscriptionTest {

    /**
     * Incident du 2026-12-15 : l'échec d'un abonnement était signalé sous son verrou. Un abonné qui, en réaction,
     * attendait un autre thread touchant l'abonnement (la membership qui le réconcilie) bloquait les deux, et la
     * membership ne publiait plus aucune topologie.
     */
    @Test
    void failure_is_signalled_outside_the_subscription_lock() {
        QueryBus localSegment = (QueryBus) Proxy.newProxyInstance(QueryBus.class.getClassLoader(),
                new Class<?>[]{QueryBus.class}, (proxy, method, args) -> {
                    throw new IllegalStateException("no handler");
                });
        DistributedSubscription<String> subscription = new DistributedSubscription<>(
                new GenericSubscriptionQueryMessage<>("key", "GetValueQuery",
                        ResponseTypes.instanceOf(String.class), ResponseTypes.instanceOf(String.class)),
                localSegment,
                true,
                null,
                null,
                8,
                Duration.ofSeconds(1),
                finished -> {
                });
        AtomicReference<Throwable> signalled = new AtomicReference<>();
        AtomicReference<Boolean> reconciledMeanwhile = new AtomicReference<>();
        subscription.updates().subscribe(update -> {
        }, failure -> {
            signalled.set(failure);
            CompletableFuture<Void> membership = CompletableFuture.runAsync(
                    () -> subscription.reconcile(Topology.EMPTY));
            try {
                membership.get(2, TimeUnit.SECONDS);
                reconciledMeanwhile.set(true);
            } catch (Exception e) {
                reconciledMeanwhile.set(false);
            }
        });

        subscription.open(Topology.EMPTY);

        assertThat(signalled.get()).isInstanceOf(QueryExecutionException.class);
        assertThat(reconciledMeanwhile.get()).isTrue();
    }
}
