package com.quantlime.infra.python;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@Tag("unit")
class GeminiDailyQuotaGateTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final GeminiDailyQuotaGate gate =
        new GeminiDailyQuotaGate(redisTemplate, new PythonEngineProperties("http://localhost", 18));

    @BeforeEach
    void setUp() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
    }

    @Test
    @DisplayName("[오늘 시도 수 조회는 카운터를 올리지 않는다 - 화면을 볼 때마다 예산이 줄면 안 된다]")
    void attemptsToday_readsWithoutIncrement() {
        // given
        given(valueOperations.get(startsWith("gemini:summarize:count:"))).willReturn("14");

        // when & then
        assertThat(gate.attemptsToday()).isEqualTo(14);
        assertThat(gate.dailyBudget()).isEqualTo(18);
        verify(valueOperations, never()).increment(anyString());
    }

    @Test
    @DisplayName("[오늘 호출이 없으면 0이다]")
    void attemptsToday_noKey_returnsZero() {
        assertThat(gate.attemptsToday()).isZero();
    }
}
