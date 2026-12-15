package com.joutio.axon.grpc.membership;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class LocalCapabilitiesTest {

    private final LocalCapabilities capabilities = new LocalCapabilities(100);
    private final AtomicInteger changes = new AtomicInteger();

    @Test
    void announces_a_name_while_at_least_one_handler_is_subscribed() {
        capabilities.onChange(changes::incrementAndGet);

        Runnable first = capabilities.addQuery("GetGame");
        Runnable second = capabilities.addQuery("GetGame");
        assertThat(capabilities.queryNames()).containsExactly("GetGame");
        assertThat(changes).hasValue(1);

        first.run();
        first.run();
        assertThat(capabilities.handlesQuery("GetGame")).isTrue();

        second.run();
        assertThat(capabilities.handlesQuery("GetGame")).isFalse();
        assertThat(changes).hasValue(2);
    }

    @Test
    void announces_commands_and_load_factor() {
        capabilities.onChange(changes::incrementAndGet);

        Runnable withdrawal = capabilities.addCommand("StartGame");
        capabilities.updateLoadFactor(150);
        capabilities.updateLoadFactor(150);

        assertThat(capabilities.commandNames()).containsExactly("StartGame");
        assertThat(capabilities.loadFactor()).isEqualTo(150);
        assertThat(changes).hasValue(2);

        withdrawal.run();
        assertThat(capabilities.commandNames()).isEmpty();
    }
}
