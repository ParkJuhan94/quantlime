package com.quantlime.videofeed.implement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.common.util.SleepUtil;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class TranscriptFetchThrottleTest {

    private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private Clock clock;

    private MockedStatic<SleepUtil> sleepUtil;
    private TranscriptFetchThrottle throttle;

    @BeforeEach
    void setUp() {
        sleepUtil = mockStatic(SleepUtil.class);
        throttle = new TranscriptFetchThrottle(redisTemplate, clock, Duration.ofSeconds(30));
    }

    @AfterEach
    void tearDown() {
        sleepUtil.close();
    }

    @Test
    @DisplayName("[첫 요청은 기다리지 않고, 10초 뒤의 다음 요청은 남은 20초를 기다린다]")
    void tryAcquire_waitsRemainingInterval() {
        // given
        given(redisTemplate.hasKey(TranscriptFetchThrottle.BLOCKED_KEY)).willReturn(false);
        given(clock.instant()).willReturn(NOW, NOW, NOW.plusSeconds(10), NOW.plusSeconds(30));
        sleepUtil.when(() -> SleepUtil.sleepMillis(anyLong())).thenReturn(true);

        // when & then
        assertThat(throttle.tryAcquire()).isTrue();
        sleepUtil.verifyNoInteractions();
        assertThat(throttle.tryAcquire()).isTrue();
        sleepUtil.verify(() -> SleepUtil.sleepMillis(20_000L));
    }

    @Test
    @DisplayName("[최소 간격이 이미 지났으면 기다리지 않는다]")
    void tryAcquire_afterInterval_doesNotWait() {
        // given
        given(redisTemplate.hasKey(TranscriptFetchThrottle.BLOCKED_KEY)).willReturn(false);
        given(clock.instant()).willReturn(NOW, NOW, NOW.plusSeconds(30), NOW.plusSeconds(30));

        // when & then
        assertThat(throttle.tryAcquire()).isTrue();
        assertThat(throttle.tryAcquire()).isTrue();
        sleepUtil.verifyNoInteractions();
    }

    @Test
    @DisplayName("[차단 표시가 있으면 기다리지도 않고 거절한다]")
    void tryAcquire_blocked_rejectsImmediately() {
        // given
        given(redisTemplate.hasKey(TranscriptFetchThrottle.BLOCKED_KEY)).willReturn(true);

        // when & then
        assertThat(throttle.tryAcquire()).isFalse();
        sleepUtil.verifyNoInteractions();
        verify(clock, never()).instant();
    }

    @Test
    @DisplayName("[간격을 기다리는 사이 차단되면 거절한다]")
    void tryAcquire_blockedWhileWaiting_rejects() {
        // given: 첫 요청의 확인 2번은 통과, 둘째 요청은 기다린 뒤의 확인에서 차단
        given(redisTemplate.hasKey(TranscriptFetchThrottle.BLOCKED_KEY)).willReturn(false, false, false, true);
        given(clock.instant()).willReturn(NOW);
        sleepUtil.when(() -> SleepUtil.sleepMillis(anyLong())).thenReturn(true);

        // when & then
        assertThat(throttle.tryAcquire()).isTrue();
        assertThat(throttle.tryAcquire()).isFalse();
    }

    @Test
    @DisplayName("[차단 표시는 12시간 뒤 저절로 풀리게 저장한다]")
    void markBlocked_storesWithCooldownTtl() {
        // given
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(clock.instant()).willReturn(NOW);

        // when
        throttle.markBlocked();

        // then
        verify(valueOperations).set(eq(TranscriptFetchThrottle.BLOCKED_KEY), any(), eq(Duration.ofHours(12)));
    }
}
