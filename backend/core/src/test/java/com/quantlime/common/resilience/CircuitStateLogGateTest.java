package com.quantlime.common.resilience;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class CircuitStateLogGateTest {

    private final CircuitStateLogGate gate = new CircuitStateLogGate();

    @Test
    @DisplayName("[열림 로그는 처음 한 번만 허용하고 이후 반복 호출은 막는다]")
    void shouldLogOpen_allowsOnlyFirstTransition() {
        assertThat(gate.shouldLogOpen()).isTrue();
        assertThat(gate.shouldLogOpen()).isFalse();
        assertThat(gate.shouldLogOpen()).isFalse();
    }

    @Test
    @DisplayName("[열린 적이 없으면 복구 로그를 허용하지 않는다]")
    void shouldLogRecovery_neverOpened_returnsFalse() {
        assertThat(gate.shouldLogRecovery()).isFalse();
    }

    @Test
    @DisplayName("[복구 로그는 열림 뒤 한 번만 허용하고, 복구 후 다시 열리면 열림 로그가 다시 허용된다]")
    void shouldLogRecovery_allowsOnceAfterOpen_thenReopenAllowedAgain() {
        gate.shouldLogOpen();

        assertThat(gate.shouldLogRecovery()).isTrue();
        assertThat(gate.shouldLogRecovery()).isFalse();
        assertThat(gate.shouldLogOpen()).isTrue();
    }
}
