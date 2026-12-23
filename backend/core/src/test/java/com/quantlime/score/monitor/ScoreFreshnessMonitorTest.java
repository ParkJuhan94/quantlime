package com.quantlime.score.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.quantlime.common.config.ClockConfig;
import com.quantlime.price.cache.DomesticMarketCalendarCache;
import com.quantlime.price.cache.DomesticMarketCalendarCache.BusinessDay;
import com.quantlime.price.cache.OverseasMarketCalendarCache;
import com.quantlime.price.cache.OverseasMarketCalendarCache.RegularSession;
import com.quantlime.score.domain.PeerGroup;
import com.quantlime.score.implement.ScoreReader;
import com.quantlime.score.monitor.ScoreGroupFreshness.MarketCoverage;
import com.quantlime.stock.domain.ListingStatus;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.service.StockMasterService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class ScoreFreshnessMonitorTest {

    private static final LocalDate MON_0824 = LocalDate.of(2026, 8, 24);
    private static final LocalDate TUE_0825 = LocalDate.of(2026, 8, 25);

    private final StockMasterService stockMasterService = mock(StockMasterService.class);
    private final ScoreReader scoreReader = mock(ScoreReader.class);
    private final DomesticMarketCalendarCache domesticCalendar = mock(DomesticMarketCalendarCache.class);
    private final OverseasMarketCalendarCache overseasCalendar = mock(OverseasMarketCalendarCache.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AtomicReference<Instant> now = new AtomicReference<>();
    private final List<Stock> stocks = new ArrayList<>();
    private final Map<String, LocalDate> latestByCode = new HashMap<>();
    private ScoreFreshnessMonitor monitor;

    @BeforeEach
    void setUp() {
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ClockConfig.KST;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        setNow("2026-08-25T19:00");
        given(stockMasterService.getAllListedStocks()).willReturn(stocks);
        given(scoreReader.findLatestScoreDateByStockCode()).willReturn(latestByCode);
        given(scoreReader.countNormalizedOn(any(), any())).willReturn(0L);
        given(domesticCalendar.businessDay()).willReturn(Optional.of(new BusinessDay(true, MON_0824)));
        given(overseasCalendar.regularSessions()).willReturn(Optional.of(List.of()));
        monitor = new ScoreFreshnessMonitor(stockMasterService, scoreReader, domesticCalendar, overseasCalendar,
            registry, clock);
    }

    @Test
    @DisplayName("[첫 수집 전에는 모든 시장·그룹 게이지가 선등록돼 있고 NaN이다 - 알림 비교식이 거짓이 된다]")
    void gaugesArePreRegisteredAsNaN() {
        for (MarketType market : MarketType.values()) {
            assertThat(coverage(market)).isNaN();
        }
        assertThat(overdue(PeerGroup.DOMESTIC)).isNaN();
        assertThat(overdue(PeerGroup.OVERSEAS)).isNaN();
    }

    @Test
    @DisplayName("[8/25 재현: KOSPI만 전날에 멈추면 KOSPI 커버리지가 0이 된다 - 그룹 최신일은 움직여 지연 지표는 못 잡는다]")
    void kospiStalled_coverageDropsButNotOverdue() {
        // given: 8/25(화) 19:00, 배치가 KOSDAQ까지만 돌고 KOSPI 직전에 끊겼다
        addStock("005930", MarketType.KOSPI, MON_0824);
        addStock("000660", MarketType.KOSPI, MON_0824);
        addStock("247540", MarketType.KOSDAQ, TUE_0825);
        addStock("086520", MarketType.KOSDAQ, TUE_0825);

        // when
        monitor.collect();

        // then
        assertThat(coverage(MarketType.KOSPI)).isZero();
        assertThat(coverage(MarketType.KOSDAQ)).isEqualTo(1.0);
        assertThat(coverage(MarketType.KONEX)).isNaN();
        assertThat(overdue(PeerGroup.DOMESTIC)).isZero();
        assertThat(gauge(ScoreFreshnessMonitor.LATEST_STOCKS, "peer_group", "domestic")).isEqualTo(2.0);
    }

    @Test
    @DisplayName("[12/04 재현: 거래대금 하위 꼬리만 멈추면 커버리지가 비율만큼 내려간다]")
    void tailStalled_coverageReflectsRatio() {
        // given: KOSPI 4종목 중 1종목만 전날에 멈춤
        addStock("A1", MarketType.KOSPI, TUE_0825);
        addStock("A2", MarketType.KOSPI, TUE_0825);
        addStock("A3", MarketType.KOSPI, TUE_0825);
        addStock("A4", MarketType.KOSPI, MON_0824);

        // when
        monitor.collect();

        // then
        assertThat(coverage(MarketType.KOSPI)).isEqualTo(0.75);
    }

    @Test
    @DisplayName("[전면 정지: 그룹 전체가 멈추면 커버리지는 1로 보이지만 지연 지표가 1이 된다]")
    void wholeGroupStalled_overdue() {
        // given: 8/21(금) 이후 국내 전체가 멈춘 채 8/25(화) 19:00
        LocalDate fri0821 = LocalDate.of(2026, 8, 21);
        addStock("005930", MarketType.KOSPI, fri0821);
        addStock("247540", MarketType.KOSDAQ, fri0821);

        // when
        monitor.collect();

        // then
        assertThat(coverage(MarketType.KOSPI)).isEqualTo(1.0);
        assertThat(overdue(PeerGroup.DOMESTIC)).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[18:30 전에는 오늘 배치가 도는 중일 수 있어 전 영업일까지만 요구한다]")
    void beforeDeadline_notOverdue() {
        // given: 8/25 17:00, 아직 8/24 스코어까지만 있음
        setNow("2026-08-25T17:00");
        addStock("005930", MarketType.KOSPI, MON_0824);

        // when
        monitor.collect();

        // then
        assertThat(overdue(PeerGroup.DOMESTIC)).isZero();
    }

    @Test
    @DisplayName("[해외: 끝난 미국 정규장의 거래일보다 최신 스코어일이 이르면 지연이다]")
    void overseasBehindLastSession_overdue() {
        // given: 8/24(월) 미국 세션(8/25 05:00 KST 종료)이 8/25 배치에 반영됐어야 한다
        when(overseasCalendar.regularSessions()).thenReturn(Optional.of(List.of(
            new RegularSession(MON_0824, OffsetDateTime.of(2026, 8, 25, 5, 0, 0, 0, ZoneOffset.ofHours(9))))));
        addStock("AAPL", MarketType.NASDAQ, LocalDate.of(2026, 8, 21));

        // when
        monitor.collect();

        // then
        assertThat(overdue(PeerGroup.OVERSEAS)).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[해외 캘린더를 모르면 해외 지연은 0으로 둔다 - 커버리지와 부재 알림이 대신 본다]")
    void overseasCalendarUnknown_notOverdue() {
        // given
        when(overseasCalendar.regularSessions()).thenReturn(Optional.empty());
        addStock("AAPL", MarketType.NASDAQ, LocalDate.of(2026, 8, 1));

        // when
        monitor.collect();

        // then
        assertThat(overdue(PeerGroup.OVERSEAS)).isZero();
    }

    @Test
    @DisplayName("[가격 미지원 종목은 분모에서 빠진다 - Toss 미커버 종목이 커버리지를 끌어내리지 않게]")
    void priceUnsupportedExcluded() {
        // given
        addStock("005930", MarketType.KOSPI, TUE_0825);
        Stock unsupported = Stock.of("999999", "미커버", MarketType.KOSPI, ListingStatus.LISTED, "업종");
        unsupported.markPriceUnsupported();
        stocks.add(unsupported);

        // when
        monitor.collect();

        // then
        assertThat(coverage(MarketType.KOSPI)).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[수집이 실패하면 이전 값을 유지하고 수집 경과 시간이 커진다]")
    void collectFailure_keepsValuesAndAgeGrows() {
        // given: 한 번 성공한 뒤 DB 조회가 실패한다
        addStock("005930", MarketType.KOSPI, TUE_0825);
        monitor.refresh();
        when(scoreReader.findLatestScoreDateByStockCode()).thenThrow(new IllegalStateException("db down"));
        setNow("2026-08-25T19:30");

        // when
        monitor.refresh();

        // then
        assertThat(coverage(MarketType.KOSPI)).isEqualTo(1.0);
        assertThat(gauge(ScoreFreshnessMonitor.COLLECT_AGE, null, null)).isEqualTo(1800.0);
    }

    @Test
    @DisplayName("[그룹 최신일의 정규화 행 수를 내보낸다 - 정규화 단계만 빠진 날을 본다]")
    void normalizedCountExported() {
        // given
        addStock("005930", MarketType.KOSPI, TUE_0825);
        when(scoreReader.countNormalizedOn(TUE_0825, PeerGroup.DOMESTIC)).thenReturn(812L);

        // when
        monitor.collect();

        // then
        assertThat(gauge(ScoreFreshnessMonitor.NORMALIZED, "peer_group", "domestic")).isEqualTo(812.0);
    }

    @Test
    @DisplayName("[측정만 부르면 값은 돌려주되 게이지는 바꾸지 않는다 - 관리자 화면 조회가 알림 지표에 끼어들지 않게]")
    void measure_returnsValuesWithoutTouchingGauges() {
        // given: 8/25(화) 19:00, 국내가 하루 늦고 KOSPI 한 종목은 이틀 늦다
        addStock("005930", MarketType.KOSPI, MON_0824);
        addStock("000660", MarketType.KOSPI, LocalDate.of(2026, 8, 21));

        // when
        ScoreGroupFreshness domestic = monitor.measure().get(0);

        // then
        assertThat(domestic.group()).isEqualTo(PeerGroup.DOMESTIC);
        assertThat(domestic.latestDate()).isEqualTo(MON_0824);
        assertThat(domestic.expectedDate()).isEqualTo(TUE_0825);
        assertThat(domestic.overdue()).isTrue();
        assertThat(domestic.markets()).contains(new MarketCoverage(MarketType.KOSPI, 1, 2));
        assertThat(coverage(MarketType.KOSPI)).isNaN();
        assertThat(overdue(PeerGroup.DOMESTIC)).isNaN();
    }

    private void addStock(String code, MarketType market, LocalDate latestScoreDate) {
        stocks.add(Stock.of(code, code + " 종목명", market, ListingStatus.LISTED, "업종"));
        latestByCode.put(code, latestScoreDate);
    }

    private void setNow(String localDateTime) {
        now.set(LocalDateTime.parse(localDateTime).atZone(ClockConfig.KST).toInstant());
    }

    private double coverage(MarketType market) {
        return gauge(ScoreFreshnessMonitor.COVERAGE, "market", market.name());
    }

    private double overdue(PeerGroup group) {
        return gauge(ScoreFreshnessMonitor.OVERDUE, "peer_group", group.getWireValue());
    }

    private double gauge(String name, String tagKey, String tagValue) {
        var search = registry.find(name);
        if (tagKey != null) {
            search = search.tag(tagKey, tagValue);
        }
        return search.gauge().value();
    }
}
