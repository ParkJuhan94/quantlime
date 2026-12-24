package com.quantlime.score.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.market.domain.RankingPeriod;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ScoreRankingCacheStoreTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private ScoreRankingCacheStore store;

    @BeforeEach
    void setUp() {
        store = new ScoreRankingCacheStore(redisTemplate, new ObjectMapper(), meterRegistry);
    }

    private double count(String result) {
        return meterRegistry.counter("score.ranking.cache.access", "result", result).count();
    }

    private ScoreRankingResponse score(String code) {
        return new ScoreRankingResponse(code, "종목" + code, "섹터", null, 1.0, 2.0, 70.0, 10.0, 20.0, 90.0,
            "BUY", null, false, null, false, 1234.5, null, null);
    }

    @Test
    @DisplayName("[저장한 랭킹은 JSON으로 직렬화돼 scope별 키에 1시간 TTL로 저장된다]")
    void save_writesJsonWithTtl() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);

        store.save("all", List.of(score("000001")));

        verify(valueOperations).set(eq("score:ranking:all"), org.mockito.ArgumentMatchers.contains("000001"),
            eq(Duration.ofHours(1)));
    }

    @Test
    @DisplayName("[캐시에 있는 JSON은 원래 응답 객체로 복원되고 hit로 집계된다]")
    void find_hit_deserializesAndCountsHit() throws Exception {
        // given
        String json = new ObjectMapper().writeValueAsString(List.of(score("000001")));
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(valueOperations.get("score:ranking:domestic")).willReturn(json);

        // when
        Optional<List<ScoreRankingResponse>> result = store.find("domestic");

        // then
        assertThat(result).isPresent();
        assertThat(result.get().get(0).stockCode()).isEqualTo("000001");
        assertThat(result.get().get(0).avgTradingValue()).isEqualTo(1234.5);
        assertThat(count("hit")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[키가 없으면 빈 Optional이고 miss로 집계된다]")
    void find_absent_countsMiss() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(valueOperations.get("score:ranking:all")).willReturn(null);

        assertThat(store.find("all")).isEmpty();
        assertThat(count("miss")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[Redis 장애는 캐시 미스로 취급해 예외 없이 DB 폴백이 가능하게 한다]")
    void find_redisDown_isTreatedAsMiss() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(valueOperations.get(anyString())).willThrow(new QueryTimeoutException("timeout"));

        assertThat(store.find("all")).isEmpty();
        assertThat(count("miss")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[깨진 JSON도 예외 없이 미스로 취급한다]")
    void find_corruptJson_isTreatedAsMiss() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(valueOperations.get("score:ranking:all")).willReturn("{not-json");

        assertThat(store.find("all")).isEmpty();
        assertThat(count("miss")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[저장 중 Redis 장애는 삼킨다(응답은 계속 나간다)]")
    void save_redisDown_isSwallowed() {
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        willThrow(new QueryTimeoutException("timeout")).given(valueOperations)
            .set(anyString(), anyString(), org.mockito.ArgumentMatchers.any(Duration.class));

        assertThatCode(() -> store.save("all", List.of(score("000001")))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("[두 번째 묶음부터는 랭킹별 해시에 저장하고, 수명은 처음 한 번만 건다 - 묶음을 더할 때마다 늘어나지 않게]")
    void save_laterPages_shareOneHashAndKeepFirstTtl() {
        given(redisTemplate.opsForHash()).willReturn(hashOperations);
        given(redisTemplate.getExpire("score:ranking:domestic:pages")).willReturn(-1L, 3000L);

        store.save("domestic", 1, List.of(score("000001")));
        store.save("domestic", 2, List.of(score("000002")));

        verify(hashOperations).put(eq("score:ranking:domestic:pages"), eq("1"), contains("000001"));
        verify(hashOperations).put(eq("score:ranking:domestic:pages"), eq("2"), contains("000002"));
        verify(redisTemplate, times(1)).expire("score:ranking:domestic:pages", Duration.ofHours(1));
    }

    @Test
    @DisplayName("[두 번째 묶음은 해시에서 읽고, 없으면 미스로 집계한다]")
    void find_laterPage_readsHashField() throws Exception {
        given(redisTemplate.opsForHash()).willReturn(hashOperations);
        given(hashOperations.get("score:ranking:domestic:pages", "1"))
            .willReturn(new ObjectMapper().writeValueAsString(List.of(score("000001"))));

        assertThat(store.find("domestic", 1).orElseThrow())
            .extracting(ScoreRankingResponse::stockCode).containsExactly("000001");
        assertThat(store.find("domestic", 2)).isEmpty();
        assertThat(count("hit")).isEqualTo(1.0);
        assertThat(count("miss")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[evictAll은 all/domestic/overseas 각각의 기본 키와 기간별·사분면별 키를 한 번에 지운다 - 애매한 부분 갱신 창을 만들지 않는다]")
    @SuppressWarnings("unchecked")
    void evictAll_deletesBaseAndPeriodKeysOfAllScopes() {
        store.evictAll();

        ArgumentCaptor<Collection<String>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(redisTemplate).delete(captor.capture());
        List<String> expected = new ArrayList<>();
        for (String scope : List.of("all", "domestic", "overseas")) {
            List<String> bases = new ArrayList<>(List.of(scope));
            for (RankingPeriod period : RankingPeriod.values()) {
                bases.add(ScoreRankingCacheStore.changeScope(scope, period));
            }
            for (String base : bases) {
                expected.add("score:ranking:" + base);
                expected.add("score:ranking:" + base + ":pages");
                for (Quadrant quadrant : Quadrant.values()) {
                    expected.add("score:ranking:" + ScoreRankingCacheStore.quadrantScope(base, quadrant));
                    expected.add("score:ranking:" + ScoreRankingCacheStore.quadrantScope(base, quadrant) + ":pages");
                }
            }
        }
        assertThat(captor.getValue()).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(captor.getValue()).contains("score:ranking:all", "score:ranking:domestic", "score:ranking:overseas");
    }

    @Test
    @DisplayName("[무효화 중 Redis 장애도 삼킨다]")
    void evictAll_redisDown_isSwallowed() {
        willThrow(new QueryTimeoutException("timeout")).given(redisTemplate).delete(anyCollection());

        assertThatCode(() -> store.evictAll()).doesNotThrowAnyException();
    }
}
