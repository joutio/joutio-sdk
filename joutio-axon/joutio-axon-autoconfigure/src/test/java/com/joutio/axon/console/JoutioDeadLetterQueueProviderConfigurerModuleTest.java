package com.joutio.axon.console;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JoutioDeadLetterQueueProviderConfigurerModuleTest {


    @Test
    void dlqIsEnabledByDefaultForKebabCaseGroups() {
        JoutioAxonDlqProperties properties = new JoutioAxonDlqProperties(null, null, null, null, null);

        assertThat(JoutioDeadLetterQueueProviderConfigurerModule.isDlqEnabled(
                "game-projection", properties)).isTrue();
    }

    @Test
    void dlqIsDisabledWhenGloballyDisabled() {
        JoutioAxonDlqProperties properties = new JoutioAxonDlqProperties(false, null, null, null, null);

        assertThat(JoutioDeadLetterQueueProviderConfigurerModule.isDlqEnabled(
                "game-projection", properties)).isFalse();
    }

    @Test
    void dlqIsDisabledForExplicitlyExcludedGroups() {
        JoutioAxonDlqProperties properties =
                new JoutioAxonDlqProperties(true, List.of("game-projection"), null, null, null);

        assertThat(JoutioDeadLetterQueueProviderConfigurerModule.isDlqEnabled(
                "game-projection", properties)).isFalse();
        assertThat(JoutioDeadLetterQueueProviderConfigurerModule.isDlqEnabled(
                "room-projection", properties)).isTrue();
    }

    @Test
    void dlqIsDisabledForSagaFqcnGroups() {
        JoutioAxonDlqProperties properties = new JoutioAxonDlqProperties(null, null, null, null, null);

        assertThat(JoutioDeadLetterQueueProviderConfigurerModule.isDlqEnabled(
                "com.joutio.game.GameFlowSaga", properties)).isFalse();
    }

    @Test
    void dlqIsDisabledForBlankGroup() {
        JoutioAxonDlqProperties properties = new JoutioAxonDlqProperties(null, null, null, null, null);

        assertThat(JoutioDeadLetterQueueProviderConfigurerModule.isDlqEnabled(
                " ", properties)).isFalse();
    }
}
