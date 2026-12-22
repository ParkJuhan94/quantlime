package com.quantlime.score.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;

import com.quantlime.score.dto.response.ScoreMapResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.PointResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.QuadrantStocksResponse;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ScoreMapCacheStoreTest {

    private static final ScoreMapResponse SCORE_MAP = new ScoreMapResponse(
        LocalDate.of(2026, 11, 27), null,
        List.of(new QuadrantStocksResponse("상승추세 눌림목", 1, null,
            List.of(new PointResponse("005380", "현대차", 68.1, 53.6)))));

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private ScoreMapCacheStore store;

    @BeforeEach
    void setUp() {
        store = new ScoreMapCacheStore(redisTemplate, new ObjectMapper(), meterRegistry);
    }

    private double count(String result) {
        return meterRegistry.counter("score.map.cache.access", "result", result).count();
    }

    @Test
    @DisplayName("[저장한 JSON을 다시 읽으면 배열로 나간 종목까지 같은 값이고 TTL은 1시간이다]")
    void saveAndFind_roundTrip() {
        // given
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        store.save("domestic", SCORE_MAP);
        verify(valueOperations).set(eq("score:map:domestic"), json.capture(), eq(Duration.ofHours(1)));
        given(valueOperations.get("score:map:domestic")).willReturn(json.getValue());

        // when & then
        assertThat(json.getValue()).contains("[\"005380\",\"현대차\",68.1,53.6]");
        assertThat(store.find("domestic")).contains(SCORE_MAP);
        assertThat(count("hit")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[키가 없거나 JSON이 깨졌거나 Redis가 죽으면 모두 미스로 취급한다]")
    void find_absentCorruptOrRedisDown_isMiss() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(valueOperations.get(anyString()))
            .willReturn(null)
            .willReturn("{not-json")
            .willThrow(new QueryTimeoutException("timeout"));

        assertThat(store.find("domestic")).isEmpty();
        assertThat(store.find("domestic")).isEmpty();
        assertThat(store.find("domestic")).isEmpty();
        assertThat(count("miss")).isEqualTo(3.0);
    }

    @Test
    @DisplayName("[evictAll은 두 시장 키를 함께 지운다]")
    void evictAll_deletesBothScopes() {
        store.evictAll();

        verify(redisTemplate).delete(List.of("score:map:domestic", "score:map:overseas"));
    }

    @Test
    @DisplayName("[저장·무효화 중 Redis 장애는 삼킨다]")
    void redisDown_isSwallowed() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        willThrow(new QueryTimeoutException("timeout")).given(valueOperations)
            .set(anyString(), anyString(), any(Duration.class));
        willThrow(new QueryTimeoutException("timeout")).given(redisTemplate).delete(anyCollection());

        assertThatCode(() -> store.save("domestic", SCORE_MAP)).doesNotThrowAnyException();
        assertThatCode(() -> store.evictAll()).doesNotThrowAnyException();
    }
}
