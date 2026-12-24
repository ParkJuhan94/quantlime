package com.quantlime.score.cache;

import com.quantlime.market.domain.RankingPeriod;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code /api/dashboard/scores?watchlistOnly=false} 전체 랭킹 응답을 통째로
 * 캐싱한다(2026-09 성능 감사) - 배치가 하루 2회만 데이터를 바꾸는데 매
 * 요청마다 {@code eligibleStockCodes}(stock⨝stock_liquidity 조인) +
 * {@code findTopScoresOrderByCompositeScoreDesc}(전 종목 IN절 + 정렬) 두
 * 쿼리를 다시 도는 건 낭비다.
 *
 * <p>{@link com.quantlime.price.cache.PriceCacheStore}와 동일하게 {@link
 * StringRedisTemplate}을 재사용한다(신규 RedisConfig/RedisTemplate 빈
 * 불필요) - 값은 JSON 문자열로 직렬화해 저장한다. 컨트롤러의 {@code limit}
 * 상한(50, {@code ScoreController} 참고)만큼만 저장해두고 조회 시 그
 * 이하로 자른다.
 *
 * <p>더 보기로 읽는 두 번째 묶음부터는 랭킹마다 해시 하나에 묶음 번호를 필드로 모은다 - 묶음마다 키를 따로 두면
 * 배치 무효화 때 지울 키가 수천 개로 늘어난다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScoreRankingCacheStore {

    private static final String KEY_PREFIX = "score:ranking:";
    // 배치는 하루 1회(15:36)뿐이라 정상 경로는 언제나 명시적 무효화
    // (MarketDataRefreshService가 정규화 직후 evict)다 - 이 TTL은 그 무효화가
    // 조용히 실패했을 때(예외 흡수 후 재시도 없음) stale 응답이 무한정
    // 남지 않게 하는 상한일 뿐이다.
    private static final Duration TTL = Duration.ofHours(1);
    // Redis가 만료 시간이 없는 키에 돌려주는 값.
    private static final Long NO_EXPIRY = -1L;
    private static final String METRIC_ACCESS = "score.ranking.cache.access";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public Optional<List<ScoreRankingResponse>> find(String scope) {
        return find(scope, () -> redisTemplate.opsForValue().get(key(scope)));
    }

    /** {@code page}번째(0부터) 묶음. 0이면 {@link #find(String)}과 같다. */
    public Optional<List<ScoreRankingResponse>> find(String scope, int page) {
        if (page == 0) {
            return find(scope);
        }
        return find(scope, () -> (String) redisTemplate.opsForHash().get(pagesKey(scope), String.valueOf(page)));
    }

    private Optional<List<ScoreRankingResponse>> find(String scope, Supplier<@Nullable String> reader) {
        String json;
        try {
            json = reader.get();
        } catch (DataAccessException e) {
            // Redis 장애를 캐시 미스로 취급한다 - 호출측(ScoreService)이 항상
            // DB 폴백을 갖고 있으므로 응답 자체는 계속 나간다(PriceCacheStore와
            // 동일한 판단, 2026-08-17 감사에서 확립된 패턴).
            log.warn("스코어 랭킹 캐시 조회 실패(Redis 연결): scope={}, error={}", scope, e.getMessage());
            meterRegistry.counter(METRIC_ACCESS, "result", "miss").increment();
            return Optional.empty();
        }
        if (json == null) {
            meterRegistry.counter(METRIC_ACCESS, "result", "miss").increment();
            return Optional.empty();
        }
        try {
            List<ScoreRankingResponse> ranking =
                objectMapper.readValue(json, new TypeReference<List<ScoreRankingResponse>>() {
                });
            meterRegistry.counter(METRIC_ACCESS, "result", "hit").increment();
            return Optional.of(ranking);
        } catch (JacksonException e) {
            log.warn("스코어 랭킹 캐시 파싱 실패: scope={}, error={}", scope, e.getMessage(), e);
            meterRegistry.counter(METRIC_ACCESS, "result", "miss").increment();
            return Optional.empty();
        }
    }

    public void save(String scope, List<ScoreRankingResponse> ranking) {
        save(scope, ranking, json -> redisTemplate.opsForValue().set(key(scope), json, TTL));
    }

    /** {@code page}번째(0부터) 묶음을 저장한다. 0이면 {@link #save(String, List)}와 같다. */
    public void save(String scope, int page, List<ScoreRankingResponse> ranking) {
        if (page == 0) {
            save(scope, ranking);
            return;
        }
        String key = pagesKey(scope);
        save(scope, ranking, json -> {
            redisTemplate.opsForHash().put(key, String.valueOf(page), json);
            // 묶음을 더할 때마다 수명을 늘리면 먼저 저장한 묶음이 TTL보다 오래 남으므로, 수명이 없을 때만 건다.
            if (Objects.equals(redisTemplate.getExpire(key), NO_EXPIRY)) {
                redisTemplate.expire(key, TTL);
            }
        });
    }

    private void save(String scope, List<ScoreRankingResponse> ranking, Consumer<String> writer) {
        try {
            writer.accept(objectMapper.writeValueAsString(ranking));
        } catch (JacksonException e) {
            log.warn("스코어 랭킹 캐시 저장 실패(직렬화): scope={}, error={}", scope, e.getMessage(), e);
        } catch (DataAccessException e) {
            log.warn("스코어 랭킹 캐시 저장 실패(Redis 연결): scope={}, error={}", scope, e.getMessage());
        }
    }

    /**
     * scope 3종(all/domestic/overseas) 키를 한꺼번에 지운다 - 배치
     * ({@code MarketDataRefreshService})가 국내·해외 정규화를 모두 마친
     * 뒤 호출한다. 개별 scope만 지우면 "domestic 배치만 끝난 상태"에서
     * all/overseas 키가 갱신 전 상태로 남는 애매한 창이 생겨, 세 키를
     * 항상 같이 무효화한다.
     */
    public void evictAll() {
        try {
            List<String> keys = new ArrayList<>();
            for (String scope : List.of("all", "domestic", "overseas")) {
                addWithQuadrants(keys, scope);
                // 기간별(1w/1mo 등) 스코어 변화량 랭킹 키도 같은 배치 결과에 의존한다.
                for (RankingPeriod period : RankingPeriod.values()) {
                    addWithQuadrants(keys, changeScope(scope, period));
                }
            }
            redisTemplate.delete(keys);
        } catch (DataAccessException e) {
            log.warn("스코어 랭킹 캐시 무효화 실패(Redis 연결): error={}", e.getMessage());
        }
    }

    /** 기간별 변화량 랭킹의 캐시 scope 문자열("domestic:1w" 등). */
    public static String changeScope(String scope, RankingPeriod period) {
        return scope + ":" + period.getCode();
    }

    /** 사분면 필터 랭킹의 캐시 scope 문자열("domestic:TREND_UP_OVERSOLD" 등). 필터가 없으면 그대로다. */
    public static String quadrantScope(String scope, @Nullable Quadrant quadrant) {
        return quadrant == null ? scope : scope + ":" + quadrant.name();
    }

    private void addWithQuadrants(List<String> keys, String scope) {
        addWithPages(keys, scope);
        for (Quadrant quadrant : Quadrant.values()) {
            addWithPages(keys, quadrantScope(scope, quadrant));
        }
    }

    private void addWithPages(List<String> keys, String scope) {
        keys.add(key(scope));
        keys.add(pagesKey(scope));
    }

    private String key(String scope) {
        return KEY_PREFIX + scope;
    }

    private String pagesKey(String scope) {
        return key(scope) + ":pages";
    }
}
