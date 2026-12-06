package com.quantlime.market.scheduler;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.common.lock.PriceRelayLeaderGate;
import com.quantlime.common.resilience.CircuitStateLogGate;
import com.quantlime.common.util.SafeExecutor;
import com.quantlime.infra.toss.TossApiClient;
import com.quantlime.infra.toss.dto.TossPriceResponse;
import com.quantlime.market.cache.DomesticListedStockCache;
import com.quantlime.market.cache.MarketRankingCache;
import com.quantlime.market.dto.response.MarketRankingResponse;
import com.quantlime.price.cache.DomesticMarketCalendarCache;
import com.quantlime.price.cache.PreviousCloseCache;
import com.quantlime.price.cache.PriceCacheStore;
import com.quantlime.price.dto.response.PriceSnapshot;
import com.quantlime.price.util.ChangeRateCalculator;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.dto.mapper.StockMapper;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 전종목(약 2,700개)의 현재가를 짧은 주기로 폴링해 (1) 급등락 랭킹을
 * 계산하고 (2) 종목별 최신 시세를 {@link PriceCacheStore}(Redis)에
 * 적재하는 유일한 가격 조회 파이프라인이다.
 *
 * <p>원래는 {@code DomesticWatchlistPriceRelayScheduler}(관심종목 전용, 당시 이름은
 * {@code PriceBroadcastScheduler})와 이 스케줄러가 각각 독립적으로 Toss를
 * 호출해, 관심종목이면서 전종목이기도 한 종목의 가격이 3~5초 창 안에서
 * 두 번 조회되는 구조였다. Toss {@code MARKET_DATA} 예산을 한 파이프라인으로
 * 통합하기 위해 이 스케줄러를 유일한 가격 조회원으로 두고,
 * {@code DomesticWatchlistPriceRelayScheduler}는 Toss를 직접 호출하지 않고 여기서
 * 저장한 Redis 스냅샷만 읽어 STOMP로 중계하도록 재설계했다(2026-07-15).
 * 이름도 "랭킹 계산기"가 아니라 "전종목 가격 스윕 파이프라인"이라는
 * 실제 역할에 맞춰 {@code MarketRankingScheduler}에서 변경함(2026-07-16).
 *
 * <p>청크(최대 14개) 사이에 {@link #TOSS_API_DELAY_MS}(120ms) 딜레이를
 * 둔다 - 딜레이 없이 연속 호출하면 스윕 하나가 순식간에 초당 토큰 버킷
 * (스펙 예시 10건/초)을 넘겨 429를 유발할 수 있음을 실제 운영 로그로
 * 확인 후 추가함(2026-07-13). 120ms는 네트워크 지연이 0이어도 초당
 * 8.33건로 여유를 두는 값 - 네트워크 왕복시간이 주는 여유는 별도
 * 안전마진으로 계산에 넣지 않는다(그 가정에 기대는 것 자체가 애초에
 * 429를 유발했던 무딜레이 설계와 같은 함정이라 판단).
 *
 * <p>청크 하나가 429 등으로 실패해도 전체 스윕을 중단하지 않고 그 청크만
 * 건너뛴다 - 다음 틱에 다시 시도되므로 일부 종목의 순위/시세가 한 틱만큼
 * 지연되는 정도로 그친다.
 */
// 로컬 scale-out 검증(SyntheticPriceFeedScheduler, price-feed.mode=synthetic)
// 에서는 이 클래스 전체를 끈다 - Toss를 호출하지 않고 합성 시세로
// 대체하기 위함(2026-09-25). 기본값(미지정)은 기존 그대로 Toss를 호출.
@Slf4j
@Component
@ConditionalOnProperty(name = "price-feed.mode", havingValue = "toss", matchIfMissing = true)
@RequiredArgsConstructor
public class DomesticMarketPriceSweepScheduler {

    private static final int TOSS_BATCH_SIZE = 200;
    private static final long TOSS_API_DELAY_MS = 120;

    // 스윕 1회 소요시간(폴링 주기 100ms를 못 따라가는지) + 청크 스킵
    // 횟수(429 등으로 그 틱의 일부 종목이 갱신되지 못한 횟수)를 계측한다.
    // 서킷 OPEN으로 틱 전체를 건너뛴 횟수는 단위가 달라 청크 메트릭이 아니라
    // CircuitStateLogGate.METRIC_TICK_SKIPPED로 따로 센다(2026-12-06).
    private static final String METRIC_SWEEP_DURATION = "market.sweep.duration";
    private static final String METRIC_CHUNK_SKIPPED = "market.sweep.chunk.skipped";
    private static final String MARKET_TAG = "domestic";

    // 서킷 OPEN 로그를 상태 전환 시점에만 남기기 위한 게이트(해외 스케줄러와 공용 헬퍼).
    private final CircuitStateLogGate circuitStateLogGate = new CircuitStateLogGate();

    private final DomesticMarketCalendarCache domesticMarketCalendarCache;
    private final DomesticListedStockCache domesticListedStockCache;
    // 필드명이 PriceCacheConfig의 @Bean 메서드명(domesticPreviousCloseCache)과
    // 일치해야 Spring이 같은 타입(PreviousCloseCache)의 두 Bean 중 이걸
    // 고른다(By-Name 디스앰비규에이션 - MarketDataRefreshTaskExecutorConfig와
    // 동일 관례). 이 스케줄러는 국내 전용이라 domestic 쪽만 주입받는다.
    private final PreviousCloseCache domesticPreviousCloseCache;
    // 필드명이 MarketRankingCacheConfig의 @Bean 메서드명(domesticMarketRankingCache)과
    // 일치해야 Spring이 같은 타입(MarketRankingCache)의 두 Bean 중 이걸
    // 고른다(By-Name 디스앰비규에이션 - PreviousCloseCache 필드와 동일 관례).
    private final MarketRankingCache domesticMarketRankingCache;
    private final TossApiClient tossApiClient;
    private final PriceCacheStore priceCacheStore;
    private final MeterRegistry meterRegistry;
    private final PriceRelayLeaderGate priceRelayLeaderGate;

    // 전용 풀(SchedulerConfig.priceSweepTaskScheduler)에서 실행 - 공용
    // 스케줄러 풀과 분리해 초당 여러 번 도는 이 틱이 cron 배치들을 뒤로
    // 밀어내지 않게 한다(2026-08-17).
    //
    // 리더 인스턴스에서만 돈다(2026-09-25, PriceRelayLeaderGate 참고) -
    // 그 전엔 인스턴스마다 각자 Toss를 호출해 인스턴스 수만큼 호출량이
    // 늘고(docs/00-sre/SRE.md §5-2 #4), 랭킹 캐시가 당시 JVM 로컬
    // 메모리뿐이라 follower 인스턴스에서는 항상 비어 있는 문제가 있었다
    // (그 캐시 자체도 같은 세션에 Redis로 옮겼다 - MarketRankingCache 참고).
    @Scheduled(fixedDelayString = "${market-ranking.poll-interval-ms:100}",
        scheduler = "priceSweepTaskScheduler")
    public void refreshRanking() {
        if (!priceRelayLeaderGate.isLeader()) {
            return;
        }
        SafeExecutor.runSafely("전종목 시세/랭킹 갱신", this::refreshOnce);
    }

    private void refreshOnce() {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            doRefresh();
        } finally {
            sample.stop(meterRegistry.timer(METRIC_SWEEP_DURATION));
        }
    }

    private void doRefresh() {
        if (!domesticMarketCalendarCache.isMarketOpenNow()) {
            return;
        }

        List<Stock> stocks = domesticListedStockCache.get();
        if (stocks.isEmpty()) {
            return;
        }

        Map<String, Stock> stockByCode = stocks.stream()
            .collect(Collectors.toMap(Stock::getStockCode, Function.identity(), (a, b) -> a));
        List<String> stockCodes = new ArrayList<>(stockByCode.keySet());
        Map<String, Double> previousCloseByStockCode = domesticPreviousCloseCache.get(stockCodes);

        List<MarketRankingResponse> ranking = new ArrayList<>();
        List<List<String>> chunks = chunk(stockCodes, TOSS_BATCH_SIZE);
        try {
            for (int i = 0; i < chunks.size(); i++) {
                ranking.addAll(fetchChunk(chunks.get(i), stockByCode, previousCloseByStockCode));
                if (i < chunks.size() - 1 && !sleepBetweenChunks()) {
                    break;
                }
            }
        } catch (CallNotPermittedException e) {
            // 서킷이 열려 있으면 이 틱을 통째로 버린다(랭킹 캐시는 이전 값 유지).
            // 100ms 주기라 매 틱 ERROR+스택트레이스를 남기면 로그가 폭주하므로
            // 열리는 순간 한 번만 WARN을 남기고 이후는 카운터만 올린다(2026-11-26).
            onCircuitOpen(e);
            return;
        }
        onCircuitRecovered();
        domesticMarketRankingCache.update(ranking);
    }

    private void onCircuitOpen(CallNotPermittedException e) {
        meterRegistry.counter(CircuitStateLogGate.METRIC_TICK_SKIPPED,
            "market", MARKET_TAG, "reason", CircuitStateLogGate.REASON_CIRCUIT_OPEN).increment();
        if (circuitStateLogGate.shouldLogOpen()) {
            log.warn("전종목 시세 갱신 중단: 토스 서킷이 열려 있어 호출을 건너뜁니다"
                + "(서킷이 닫힐 때까지 이 로그는 다시 남기지 않음): error={}", e.getMessage());
        }
    }

    private void onCircuitRecovered() {
        if (circuitStateLogGate.shouldLogRecovery()) {
            log.info("전종목 시세 갱신 재개: 토스 서킷 호출이 다시 허용됩니다");
        }
    }

    private boolean sleepBetweenChunks() {
        try {
            Thread.sleep(TOSS_API_DELAY_MS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("전종목 시세 갱신 중단: 인터럽트 발생");
            return false;
        }
    }

    private List<MarketRankingResponse> fetchChunk(
        List<String> chunkCodes, Map<String, Stock> stockByCode, Map<String, Double> previousCloseByStockCode) {
        TossPriceResponse response;
        try {
            response = tossApiClient.getCurrentPrices(String.join(",", chunkCodes));
        } catch (ExternalApiException e) {
            log.warn("전종목 시세 조회 중 일부 청크 스킵(다음 틱에 재시도): error={}", e.getMessage());
            meterRegistry.counter(METRIC_CHUNK_SKIPPED, "reason", e.getCode()).increment();
            return List.of();
        }

        List<TossPriceResponse.TossPrice> prices = response.result();
        if (prices == null) {
            return List.of();
        }

        // 종목당 개별 Redis SET 왕복(청크당 최대 200회) 대신 청크 전체를
        // 파이프라인 하나로 저장한다(2026-08-19, PriceCacheStore.saveAll 참고).
        List<PriceSnapshot> snapshots = new ArrayList<>();
        List<MarketRankingResponse> result = new ArrayList<>();
        for (TossPriceResponse.TossPrice price : prices) {
            CachedPrice cached = cacheAndRank(price, stockByCode, previousCloseByStockCode);
            if (cached == null) {
                continue;
            }
            snapshots.add(cached.snapshot());
            if (cached.ranking() != null) {
                result.add(cached.ranking());
            }
        }
        priceCacheStore.saveAll(snapshots);
        return result;
    }

    /**
     * 심볼 하나의 시세 스냅샷은 (previousClose 유무와 무관하게) 항상
     * 만들고, 랭킹은 등락률을 계산할 수 있는 경우에만 채운다 -
     * {@code DomesticWatchlistPriceRelayScheduler}가 이 캐시를 그대로 브로드캐스트하므로,
     * 관심종목인데 전일종가가 없는 경우에도 시세 자체는 화면에 보여야
     * 한다(과거 PriceBroadcastScheduler.toBroadcastMessage와 동일한 규칙).
     * 실제 Redis 저장은 fetchChunk가 청크 단위로 한 번에 파이프라인한다.
     */
    @Nullable
    private CachedPrice cacheAndRank(
        TossPriceResponse.TossPrice price, Map<String, Stock> stockByCode,
        Map<String, Double> previousCloseByStockCode) {
        if (!StringUtils.hasText(price.lastPrice())) {
            return null;
        }
        Long currentPrice = parseLastPrice(price.lastPrice());
        if (currentPrice == null) {
            // 정수가 아닌 lastPrice가 하나라도 오면 여기서 예외가 나
            // fetchChunk의 종목 루프를 뚫고 doRefresh까지 전파돼(그 위는
            // ExternalApiException만 잡는다) 그 틱의 랭킹 갱신 + 남은 청크가
            // 통째로 스킵된다 - "나쁜 종목은 건너뛰고 계속 간다"는 이
            // 클래스의 설계 철학에 맞춰 해당 심볼만 버린다.
            log.warn("현재가 파싱 실패로 해당 종목만 스킵: symbol={}, lastPrice={}",
                price.symbol(), price.lastPrice());
            return null;
        }
        Double previousClose = previousCloseByStockCode.get(price.symbol());
        Double changeRate = ChangeRateCalculator.calculate(currentPrice.doubleValue(), previousClose);
        PriceSnapshot snapshot = new PriceSnapshot(price.symbol(), currentPrice.doubleValue(), changeRate, price.timestamp());

        Stock stock = stockByCode.get(price.symbol());
        if (stock == null || changeRate == null) {
            return new CachedPrice(snapshot, null);
        }
        // 거래량/거래대금/통화는 이 자체 계산 경로(국내 관심종목만 보기 전용,
        // MarketRankingCache)에서 다루지 않는 값이라 null - Toss `prices`가
        // 애초에 거래량을 안 주고(PriceSnapshot 주석 참고), 통화는 국내
        // 전용 경로라 항상 KRW이므로 프론트에서 굳이 표시할 필요가 없다.
        // 스코어는 이 100ms 스윕이 아니라 MarketRankingService.enrichWithScore가
        // 응답 직전에 한 번만 조인한다(MarketRankingResponse 주석 참고) - 전종목을
        // 매 틱마다 스코어 DB까지 조회하면 이 스케줄러의 핵심 성능 전제가 깨진다.
        MarketRankingResponse ranking = new MarketRankingResponse(stock.getStockCode(), stock.getStockName(),
            stock.getSector(), currentPrice.doubleValue(), changeRate, null, null, null,
            StockMapper.toLogoUrl(stock), true, null, null, null);
        return new CachedPrice(snapshot, ranking);
    }

    private record CachedPrice(PriceSnapshot snapshot, @Nullable MarketRankingResponse ranking) {
    }

    @Nullable
    private Long parseLastPrice(String lastPrice) {
        try {
            return Long.parseLong(lastPrice.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private List<List<String>> chunk(List<String> items, int size) {
        int chunkCount = (items.size() + size - 1) / size;
        return IntStream.range(0, chunkCount)
            .mapToObj(i -> items.subList(i * size, Math.min(items.size(), (i + 1) * size)))
            .toList();
    }
}
