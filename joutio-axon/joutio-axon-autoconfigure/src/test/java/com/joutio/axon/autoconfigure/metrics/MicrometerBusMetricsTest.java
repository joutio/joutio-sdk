package com.joutio.axon.autoconfigure.metrics;

import com.joutio.axon.grpc.BusMetrics.Outcome;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class MicrometerBusMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final MicrometerBusMetrics metrics = new MicrometerBusMetrics(registry);

    @Test
    void times_commands_and_queries_by_name_and_outcome() {
        metrics.commandSent("StartGameCommand", Outcome.SUCCESS, Duration.ofMillis(4));
        metrics.commandSent("StartGameCommand", Outcome.SUCCESS, Duration.ofMillis(6));
        metrics.commandSent("StartGameCommand", Outcome.TIMEOUT, Duration.ofSeconds(10));
        metrics.querySent("GetGameQuery", Outcome.FAILURE, Duration.ofMillis(2));

        Timer success = registry.get(MicrometerBusMetrics.COMMAND_TIMER)
                .tags("command", "StartGameCommand", "outcome", "success").timer();
        assertThat(success.count()).isEqualTo(2);
        assertThat(registry.get(MicrometerBusMetrics.COMMAND_TIMER).tags("outcome", "timeout").timer().count())
                .isEqualTo(1);
        assertThat(registry.get(MicrometerBusMetrics.QUERY_TIMER)
                .tags("query", "GetGameQuery", "outcome", "failure").timer().count()).isEqualTo(1);
    }

    @Test
    void counts_received_updates_by_query() {
        metrics.updateReceived("GetGameQuery");
        metrics.updateReceived("GetGameQuery");

        assertThat(registry.get(MicrometerBusMetrics.UPDATE_COUNTER).tags("query", "GetGameQuery").counter().count())
                .isEqualTo(2);
    }
}
