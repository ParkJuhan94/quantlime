package com.quantlime.score.cache;

import com.quantlime.score.dto.response.ScoreMapResponse;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code /api/dashboard/score-map} 응답 캐시. 배치 뒤 명시적으로 비우고 TTL은 그 무효화가 실패했을 때의 상한이며, Redis
 * 장애는 미스로 취급한다 - 모두 {@link ScoreRankingCacheStore}와 같은 규칙이다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScoreMapCacheStore {

    private static final String KEY_PREFIX = "score:map:";
    private static final Duration TTL = Duration.ofHours(1);
    private static final String METRIC_ACCESS = "score.map.cache.access";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public Optional<ScoreMapResponse> find(String scope) {
        Optional<ScoreMapResponse> cached = read(scope);
        meterRegistry.counter(METRIC_ACCESS, "result", cached.isPresent() ? "hit" : "miss").increment();
        return cached;
    }

    private Optional<ScoreMapResponse> read(String scope) {
        try {
            String json = redisTemplate.opsForValue().get(KEY_PREFIX + scope);
            return json == null ? Optional.empty() : Optional.of(objectMapper.readValue(json, ScoreMapResponse.class));
        } catch (DataAccessException e) {
            log.warn("신호 지도 캐시 조회 실패(Redis 연결): scope={}, error={}", scope, e.getMessage());
        } catch (JacksonException e) {
            log.warn("신호 지도 캐시 파싱 실패: scope={}, error={}", scope, e.getMessage(), e);
        }
        return Optional.empty();
    }

    public void save(String scope, ScoreMapResponse scoreMap) {
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + scope, objectMapper.writeValueAsString(scoreMap), TTL);
        } catch (JacksonException e) {
            log.warn("신호 지도 캐시 저장 실패(직렬화): scope={}, error={}", scope, e.getMessage(), e);
        } catch (DataAccessException e) {
            log.warn("신호 지도 캐시 저장 실패(Redis 연결): scope={}, error={}", scope, e.getMessage());
        }
    }

    public void evictAll() {
        try {
            redisTemplate.delete(List.of(KEY_PREFIX + "domestic", KEY_PREFIX + "overseas"));
        } catch (DataAccessException e) {
            log.warn("신호 지도 캐시 무효화 실패(Redis 연결): error={}", e.getMessage());
        }
    }
}
