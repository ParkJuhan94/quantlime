package com.quantlime.score.monitor;

import com.quantlime.price.cache.DomesticMarketCalendarCache;
import com.quantlime.price.cache.OverseasMarketCalendarCache;
import com.quantlime.score.domain.PeerGroup;
import com.quantlime.score.implement.ScoreReader;
import com.quantlime.score.monitor.ScoreGroupFreshness.MarketCoverage;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.service.StockMasterService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 스코어가 실제로 갱신됐는지를 시장별로 내보낸다(2026-12-07, 스코어 조용한 정지 감시).
 *
 * <p>기존 알림은 크래시·컨슈머 정지·서킷 같은 원인만 봤다. 2026-08-25 KOSPI 정지(3주 뒤 발견)와 2026-12-04 로컬
 * 캐치업(서킷 OPEN으로 삼킨 실패를 "완료"로 세어 "갱신 완료" 로그를 남긴 채 국내 1,085종목이 멈춤)은 둘 다 에러 없이
 * 지나갔다. 그래서 원인이 아니라 결과(DB의 최신 스코어일)를 본다. 지표 셋이 서로의 사각을 메운다.
 *
 * <ul>
 *   <li>{@value #COVERAGE}: 시장별로, 피어그룹 최신 스코어일에 스코어가 있는 종목 비율(상장·가격지원 종목 기준).
 *       시장 하나만 멈추거나(8/25) 거래대금 하위 꼬리만 빠지면(12/04) 내려간다. 그룹 전체가 멈추면 최신일 자체가 안
 *       움직여 1로 보이는 사각이 있다.
 *   <li>{@value #OVERDUE}: 그룹 최신 스코어일이 {@link ScoreFreshnessDeadline}의 기대일보다 이르면 1. 위 사각(전면 정지,
 *       고아 락, 그룹 전체 실패)을 맡는다.
 *   <li>{@value #NORMALIZED}: 그룹 최신일에 횡단면 백분위가 채워진 행 수. 스코어는 있는데 정규화 단계만 빠진 날을 본다.
 * </ul>
 *
 * <p>모든 시장·그룹 게이지는 기동 시 선등록한다. 첫 수집 전엔 NaN(알림 비교식이 거짓)이고, 수집이 계속 실패하면
 * {@value #COLLECT_AGE}가 커진다. 조회는 배치가 매일 쓰는 종목별 최신일 조회({@code uk_score_stock_date}) 한 번과
 * 그룹별 count 두 번이다.
 */
@Slf4j
@Component
public class ScoreFreshnessMonitor {

    static final String COVERAGE = "quantlime.score.coverage.ratio";
    static final String OVERDUE = "quantlime.score.batch.overdue";
    static final String NORMALIZED = "quantlime.score.normalized.stocks";
    static final String LATEST_STOCKS = "quantlime.score.latest.stocks";
    static final String LATEST_DATE = "quantlime.score.latest.date.timestamp";
    static final String COLLECT_AGE = "quantlime.score.freshness.collect.age";

    private final StockMasterService stockMasterService;
    private final ScoreReader scoreReader;
    private final DomesticMarketCalendarCache domesticCalendar;
    private final OverseasMarketCalendarCache overseasCalendar;
    private final Clock clock;
    private final Map<MarketType, DoubleHolder> coverageByMarket = new EnumMap<>(MarketType.class);
    private final Map<PeerGroup, DoubleHolder> overdueByGroup = new EnumMap<>(PeerGroup.class);
    private final Map<PeerGroup, DoubleHolder> normalizedByGroup = new EnumMap<>(PeerGroup.class);
    private final Map<PeerGroup, DoubleHolder> latestStocksByGroup = new EnumMap<>(PeerGroup.class);
    private final Map<PeerGroup, DoubleHolder> latestDateByGroup = new EnumMap<>(PeerGroup.class);
    private final AtomicLong lastSuccessEpochSecond;

    public ScoreFreshnessMonitor(StockMasterService stockMasterService, ScoreReader scoreReader,
        DomesticMarketCalendarCache domesticCalendar, OverseasMarketCalendarCache overseasCalendar,
        MeterRegistry meterRegistry, Clock clock) {
        this.stockMasterService = stockMasterService;
        this.scoreReader = scoreReader;
        this.domesticCalendar = domesticCalendar;
        this.overseasCalendar = overseasCalendar;
        this.clock = clock;
        this.lastSuccessEpochSecond = new AtomicLong(Instant.now(clock).getEpochSecond());
        for (MarketType market : MarketType.values()) {
            coverageByMarket.put(market, register(meterRegistry, COVERAGE, "market", market.name(), null,
                "피어그룹 최신 스코어일에 스코어가 있는 종목 비율(상장·가격지원 종목 기준, 종목이 없으면 NaN)"));
        }
        for (PeerGroup group : PeerGroup.values()) {
            String tag = group.getWireValue();
            overdueByGroup.put(group, register(meterRegistry, OVERDUE, "peer_group", tag, null,
                "그룹 최신 스코어일이 기대일(평일 18:30 KST 마감, 휴장일 제외)보다 이르면 1"));
            normalizedByGroup.put(group, register(meterRegistry, NORMALIZED, "peer_group", tag, null,
                "그룹 최신 스코어일에 횡단면 백분위가 채워진 스코어 행 수"));
            latestStocksByGroup.put(group, register(meterRegistry, LATEST_STOCKS, "peer_group", tag, null,
                "그룹 최신 스코어일에 스코어가 있는 종목 수"));
            latestDateByGroup.put(group, register(meterRegistry, LATEST_DATE, "peer_group", tag, "seconds",
                "그룹 최신 스코어일(KST 0시, epoch 초)"));
        }
        Gauge.builder(COLLECT_AGE, this, monitor -> monitor.collectAgeSeconds())
            .baseUnit("seconds")
            .description("마지막으로 스코어 신선도 수집에 성공한 뒤 지난 시간")
            .register(meterRegistry);
    }

    // 주기는 로컬 재현(시나리오마다 DB를 바꿔 지표를 다시 볼 때)에서만 줄인다 - 알림 for 값들은 10분 주기를 전제로 한다.
    @Scheduled(fixedDelayString = "${score-freshness.collect-interval-ms:600000}", initialDelay = 60_000)
    public void refresh() {
        try {
            collect();
        } catch (RuntimeException e) {
            log.warn("스코어 신선도 수집 실패(이전 값을 유지): {}", e.getMessage());
        }
    }

    void collect() {
        for (ScoreGroupFreshness freshness : measure()) {
            record(freshness);
        }
        lastSuccessEpochSecond.set(Instant.now(clock).getEpochSecond());
    }

    /** 지금 DB 기준으로 그룹별 신선도를 잰다. 게이지는 바꾸지 않아 관리자 화면이 필요할 때마다 불러도 된다. */
    public List<ScoreGroupFreshness> measure() {
        ZonedDateTime now = ZonedDateTime.now(clock);
        List<Stock> stocks = stockMasterService.getAllListedStocks().stream()
            .filter(stock -> !stock.isPriceUnsupported())
            .toList();
        Map<String, LocalDate> latestByCode = scoreReader.findLatestScoreDateByStockCode();
        return Arrays.stream(PeerGroup.values())
            .map(group -> measureGroup(group, stocks, latestByCode, now))
            .toList();
    }

    private ScoreGroupFreshness measureGroup(PeerGroup group, List<Stock> stocks,
        Map<String, LocalDate> latestByCode, ZonedDateTime now) {
        List<Stock> members = stocks.stream().filter(stock -> peerGroupOf(stock) == group).toList();
        LocalDate groupLatest = members.stream()
            .map(stock -> latestByCode.get(stock.getStockCode()))
            .filter(Objects::nonNull)
            .max(LocalDate::compareTo)
            .orElse(null);
        LocalDate expected = expectedDate(group, now).orElse(null);
        boolean overdue = expected != null && !members.isEmpty()
            && (groupLatest == null || groupLatest.isBefore(expected));
        long normalized = groupLatest == null ? 0 : scoreReader.countNormalizedOn(groupLatest, group);
        return new ScoreGroupFreshness(group, groupLatest, expected, overdue,
            countOn(members, latestByCode, groupLatest), normalized,
            measureMarkets(group, members, latestByCode, groupLatest));
    }

    private static List<MarketCoverage> measureMarkets(PeerGroup group, List<Stock> members,
        Map<String, LocalDate> latestByCode, @Nullable LocalDate groupLatest) {
        return Arrays.stream(MarketType.values())
            .filter(market -> peerGroupOf(market) == group)
            .map(market -> {
                List<Stock> inMarket = members.stream().filter(stock -> stock.getMarketType() == market).toList();
                return new MarketCoverage(market, countOn(inMarket, latestByCode, groupLatest), inMarket.size());
            })
            .toList();
    }

    private Optional<LocalDate> expectedDate(PeerGroup group, ZonedDateTime now) {
        return group == PeerGroup.DOMESTIC
            ? Optional.of(ScoreFreshnessDeadline.expectedDomestic(now, domesticCalendar.businessDay()))
            : overseasCalendar.regularSessions().flatMap(sessions -> ScoreFreshnessDeadline.expectedOverseas(now, sessions));
    }

    private void record(ScoreGroupFreshness freshness) {
        PeerGroup group = freshness.group();
        LocalDate latest = freshness.latestDate();
        freshness.markets().forEach(market -> holder(coverageByMarket, market.market()).set(market.ratio()));
        holder(latestStocksByGroup, group).set((double) freshness.latestStocks());
        holder(latestDateByGroup, group).set(latest == null
            ? Double.NaN : latest.atStartOfDay(clock.getZone()).toEpochSecond());
        holder(normalizedByGroup, group).set((double) freshness.normalizedStocks());
        holder(overdueByGroup, group).set(freshness.overdue() ? 1 : 0);
        if (freshness.overdue()) {
            log.warn("스코어 갱신 지연: peerGroup={}, 최신스코어일={}, 기대일={}", group, latest, freshness.expectedDate());
        }
    }

    private static long countOn(List<Stock> stocks, Map<String, LocalDate> latestByCode, @Nullable LocalDate date) {
        if (date == null) {
            return 0;
        }
        return stocks.stream().filter(stock -> date.equals(latestByCode.get(stock.getStockCode()))).count();
    }

    private static PeerGroup peerGroupOf(Stock stock) {
        return peerGroupOf(stock.getMarketType());
    }

    private static PeerGroup peerGroupOf(MarketType market) {
        return market.isDomestic() ? PeerGroup.DOMESTIC : PeerGroup.OVERSEAS;
    }

    private static DoubleHolder register(MeterRegistry registry, String name, String tagKey, String tagValue,
        @Nullable String baseUnit, String description) {
        DoubleHolder holder = new DoubleHolder();
        Gauge.builder(name, holder, DoubleHolder::get)
            .tag(tagKey, tagValue)
            .baseUnit(baseUnit)
            .description(description)
            .register(registry);
        return holder;
    }

    private static <K> DoubleHolder holder(Map<K, DoubleHolder> holders, K key) {
        return Objects.requireNonNull(holders.get(key), "생성자에서 모든 키를 선등록한다");
    }

    private double collectAgeSeconds() {
        return Math.max(0, Instant.now(clock).getEpochSecond() - lastSuccessEpochSecond.get());
    }

    /** 게이지 값 holder - 첫 수집 전엔 NaN이라 알림 비교식이 거짓이 된다. */
    private static final class DoubleHolder {
        private final AtomicLong bits = new AtomicLong(Double.doubleToRawLongBits(Double.NaN));

        double get() {
            return Double.longBitsToDouble(bits.get());
        }

        void set(double value) {
            bits.set(Double.doubleToRawLongBits(value));
        }
    }
}
