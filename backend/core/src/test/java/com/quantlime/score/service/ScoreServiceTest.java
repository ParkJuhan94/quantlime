package com.quantlime.score.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.common.config.ClockConfig;
import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.common.exception.NotFoundException;
import com.quantlime.infra.python.PythonEngineClient;
import com.quantlime.infra.python.dto.CrossSectionNormalizeApiResponse;
import com.quantlime.infra.python.dto.ScoreBatchApiRequest;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.DailyScoreSeriesApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.DivergenceApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.StockScoreSeriesApiResponse;
import com.quantlime.infra.python.exception.PythonEngineErrorCode;
import com.quantlime.market.domain.RankingPeriod;
import com.quantlime.price.OverseasDailyPriceFixture;
import com.quantlime.price.domain.DomesticDailyPrice;
import com.quantlime.price.domain.StockLiquidity;
import com.quantlime.price.implement.DailyPriceReader;
import com.quantlime.price.implement.StockLiquidityReader;
import com.quantlime.price.service.DomesticDailyPriceService;
import com.quantlime.score.cache.ScoreRankingCacheStore;
import com.quantlime.score.domain.Divergence;
import com.quantlime.score.domain.PeerGroup;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.domain.Score;
import com.quantlime.score.dto.response.ScoreHistoryResponse;
import com.quantlime.score.dto.response.ScoreHistoryResponse.ScorePointResponse;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import com.quantlime.score.dto.response.ScoreResponse;
import com.quantlime.score.dto.response.WatchlistStateResponse;
import com.quantlime.score.implement.ScoreAppender;
import com.quantlime.score.implement.ScoreEngineProcessor;
import com.quantlime.score.implement.ScoreReader;
import com.quantlime.stock.StockFixture;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.service.StockMasterService;
import com.quantlime.user.UserFixture;
import com.quantlime.user.domain.User;
import com.quantlime.watchlist.WatchlistGroupFixture;
import com.quantlime.watchlist.domain.Watchlist;
import com.quantlime.watchlist.implement.WatchlistReader;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ScoreServiceTest {

    private static final String STOCK_CODE = "005930";
    private static final Clock CLOCK =
        Clock.fixed(LocalDate.of(2026, 10, 1).atStartOfDay(ClockConfig.KST).toInstant(), ClockConfig.KST);

    @Mock
    private DomesticDailyPriceService domesticDailyPriceService;

    @Mock
    private DailyPriceReader dailyPriceReader;

    @Mock
    private PythonEngineClient pythonEngineClient;

    @Mock
    private ScoreAppender scoreAppender;

    @Mock
    private ScoreReader scoreReader;

    @Mock
    private StockLiquidityReader stockLiquidityReader;

    @Mock
    private WatchlistReader watchlistReader;

    @Mock
    private StockMasterService stockMasterService;

    @Mock
    private ScoreRankingCacheStore scoreRankingCacheStore;

    @Spy
    private MeterRegistry meterRegistry = new SimpleMeterRegistry();

    private ScoreService scoreService;

    @BeforeEach
    void setUp() {
        scoreService = new ScoreService(domesticDailyPriceService, dailyPriceReader,
            new ScoreEngineProcessor(pythonEngineClient, meterRegistry, Clock.systemDefaultZone()), scoreAppender, scoreReader,
            stockLiquidityReader, watchlistReader, stockMasterService, scoreRankingCacheStore, CLOCK);
    }

    @Test
    @DisplayName("[OHLCV 이력이 없으면 퀀트 엔진을 호출하지 않는다]")
    void recalculateScore_noDailyPrices_skipsPythonCall() {
        // given
        given(domesticDailyPriceService.getDailyPrices(anyList(), any(), any()))
            .willReturn(List.of());

        // when
        scoreService.recalculateDomesticScore(STOCK_CODE);

        // then
        verify(pythonEngineClient, never()).calculateScoreSeries(any());
        verify(scoreAppender, never()).saveAll(any());
    }

    @Test
    @DisplayName("[OHLCV 이력이 있으면 퀀트 엔진을 호출하고 결과를 저장에 위임한다]")
    void recalculateScore_hasDailyPrices_callsPythonAndDelegatesPersistence() {
        // given
        given(domesticDailyPriceService.getDailyPrices(anyList(), any(), any()))
            .willReturn(List.of(domesticDailyPrice(LocalDate.of(2026, 7, 3))));
        ScoreSeriesBatchApiResponse response =
            new ScoreSeriesBatchApiResponse(List.of(successResponse(STOCK_CODE, 82.0)));
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class)))
            .willReturn(response);

        // when
        scoreService.recalculateDomesticScore(STOCK_CODE);

        // then
        verify(scoreAppender).saveAll(response.scores());
    }

    @Test
    @DisplayName("[퀀트 엔진 호출이 실패하면 예외가 그대로 전파되고 저장은 위임되지 않는다]")
    void recalculateScore_pythonEngineFails_propagatesAndSkipsPersistence() {
        // given
        given(domesticDailyPriceService.getDailyPrices(anyList(), any(), any()))
            .willReturn(List.of(domesticDailyPrice(LocalDate.of(2026, 7, 3))));
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class)))
            .willThrow(new ExternalApiException(PythonEngineErrorCode.SCORE_CALCULATION_FAILED));

        // when & then: 예외는 상위(WatchlistService/스케줄러)에서 잡으므로 여기선 전파돼야 함
        assertThatThrownBy(() -> scoreService.recalculateDomesticScore(STOCK_CODE))
            .isInstanceOf(ExternalApiException.class);
        verify(scoreAppender, never()).saveAll(any());
    }

    @Test
    @DisplayName("[상장 종목이 없으면 일괄 재계산 시 퀀트 엔진을 호출하지 않는다]")
    void recalculateAllListedScores_noListedStocks_skipsPythonCall() {
        // given
        given(stockMasterService.getAllListedStocks()).willReturn(List.of());

        // when
        scoreService.recalculateAllListedScores();

        // then
        verify(pythonEngineClient, never()).calculateScoreSeries(any());
    }

    @Test
    @DisplayName("[상장 종목이 있으면 일괄 조회 후 결과 저장을 위임한다]")
    void recalculateAllListedScores_withListedStocks_delegatesPersistenceOfAllResults() {
        // given
        String secondCode = "000660";
        given(stockMasterService.getAllListedStocks()).willReturn(List.of(
            StockFixture.createStock(STOCK_CODE, "삼성전자"), StockFixture.createStock(secondCode, "SK하이닉스")));
        given(domesticDailyPriceService.getDailyPrices(anyList(), any(), any()))
            .willReturn(List.of(domesticDailyPrice(STOCK_CODE), domesticDailyPrice(secondCode)));
        ScoreSeriesBatchApiResponse response = new ScoreSeriesBatchApiResponse(List.of(
            successResponse(STOCK_CODE, 70.0), successResponse(secondCode, 60.0)));
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class)))
            .willReturn(response);

        // when
        scoreService.recalculateAllListedScores();

        // then
        verify(scoreAppender).saveAll(response.scores());
    }

    @Test
    @DisplayName("[일부 종목만 OHLCV 이력이 있으면 이력 없는 종목은 배치 요청에서 제외한다]")
    void recalculateAllListedScores_someStocksHaveNoHistory_excludesThemFromRequest() {
        // given: 방금 등록되어 백필이 아직 안 끝난 종목은 이력이 0건일 수 있다.
        // 이걸 그대로 요청에 포함하면 퀀트 엔진이 빈 OHLCV 때문에 실패해
        // 같은 배치의 다른 종목 스코어까지 갱신되지 못하므로, 사전에 제외해야 한다.
        String noHistoryCode = "000660";
        given(stockMasterService.getAllListedStocks()).willReturn(List.of(
            StockFixture.createStock(STOCK_CODE, "삼성전자"), StockFixture.createStock(noHistoryCode, "SK하이닉스")));
        given(domesticDailyPriceService.getDailyPrices(anyList(), any(), any()))
            .willReturn(List.of(domesticDailyPrice(STOCK_CODE)));
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class)))
            .willReturn(new ScoreSeriesBatchApiResponse(List.of(successResponse(STOCK_CODE, 70.0))));

        // when
        scoreService.recalculateAllListedScores();

        // then
        ArgumentCaptor<ScoreBatchApiRequest> requestCaptor =
            ArgumentCaptor.forClass(ScoreBatchApiRequest.class);
        verify(pythonEngineClient).calculateScoreSeries(requestCaptor.capture());
        assertThat(requestCaptor.getValue().stocks())
            .extracting(ScoreBatchApiRequest.StockScoreApiRequest::stockCode)
            .containsExactly(STOCK_CODE);
    }

    @Test
    @DisplayName("[대상 종목이 청크 크기를 넘으면 여러 번 나눠 호출하고, 한 청크가 실패해도 나머지는 계속 진행한다]")
    void recalculateAllListedScores_exceedsChunkSize_splitsIntoMultipleBatchCallsAndIsolatesFailure() {
        // given: 청크 크기(100)를 넘는 101개 종목 - 마지막 종목만 별도 청크로 분리돼야 한다
        List<Stock> stocks = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            stocks.add(StockFixture.createStock("A%05d".formatted(i), "종목" + i));
        }
        stocks.add(StockFixture.createStock(STOCK_CODE, "삼성전자"));
        given(stockMasterService.getAllListedStocks()).willReturn(stocks);
        given(domesticDailyPriceService.getDailyPrices(anyList(), any(), any()))
            .willReturn(List.of(domesticDailyPrice(STOCK_CODE)));
        // 첫 청크(100개)는 실패, 두 번째 청크(1개)는 성공 - 첫 청크 실패가 두 번째 청크 실행을 막지 않아야 함
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class)))
            .willThrow(new ExternalApiException(PythonEngineErrorCode.SCORE_CALCULATION_FAILED))
            .willReturn(new ScoreSeriesBatchApiResponse(List.of(successResponse(STOCK_CODE, 70.0))));

        // when
        scoreService.recalculateAllListedScores();

        // then
        verify(pythonEngineClient, times(2)).calculateScoreSeries(any());
        verify(scoreAppender, times(1)).saveAll(any());
    }

    @Test
    @DisplayName("[저장된 스코어가 있으면 조회한다]")
    void getScore_found_returnsResponse() {
        // given
        Score score = Score.of(STOCK_CODE, LocalDate.now(), 80.0, 40.0, 65.0,
            null, null, Divergence.of(false, null), false);
        given(scoreReader.findTopByStockCodeOrderByScoreDateDesc(STOCK_CODE))
            .willReturn(Optional.of(score));

        // when
        ScoreResponse response = scoreService.getScore(STOCK_CODE);

        // then
        assertThat(response.stockCode()).isEqualTo(STOCK_CODE);
        assertThat(response.compositeScore()).isEqualTo(65.0);
    }

    @Test
    @DisplayName("[사분면이 저장돼 있으면 한글 표시명으로 변환해 응답한다]")
    void getScore_withQuadrant_returnsQuadrantLabel() {
        // given
        Score score = Score.of(STOCK_CODE, LocalDate.now(), 80.0, 40.0, 65.0,
            null, Quadrant.TREND_UP_OVERSOLD, Divergence.of(false, null), false);
        given(scoreReader.findTopByStockCodeOrderByScoreDateDesc(STOCK_CODE))
            .willReturn(Optional.of(score));

        // when
        ScoreResponse response = scoreService.getScore(STOCK_CODE);

        // then
        assertThat(response.quadrant()).isEqualTo("상승추세 눌림목");
    }

    @Test
    @DisplayName("[일봉이 60거래일 미만이면 산출일까지의 일수를 응답하고, 충분하면 null이다]")
    void getScore_shortHistory_returnsDays() {
        // given
        LocalDate scoreDate = LocalDate.of(2026, 12, 22);
        Score score = Score.of("NLST", scoreDate, 100.0, 100.0, 100.0,
            null, Quadrant.TREND_UP_OVERSOLD, Divergence.of(false, null), false);
        given(scoreReader.findTopByStockCodeOrderByScoreDateDesc("NLST")).willReturn(Optional.of(score));
        given(dailyPriceReader.findShortHistoryDays(List.of("NLST"), scoreDate, 60))
            .willReturn(Map.of("NLST", 15), Map.of());

        // when & then
        assertThat(scoreService.getScore("NLST").shortHistoryDays()).isEqualTo(15);
        assertThat(scoreService.getScore("NLST").shortHistoryDays()).isNull();
    }

    @Test
    @DisplayName("[저장된 스코어가 없으면 예외가 발생한다]")
    void getScore_notFound_throwsNotFoundException() {
        // given
        given(scoreReader.findTopByStockCodeOrderByScoreDateDesc(STOCK_CODE))
            .willReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> scoreService.getScore(STOCK_CODE))
            .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("[점수 이력은 사분면을 표시명으로 바꾸고, 한 축이 없는 날은 null로 둔다]")
    void getScoreHistory_mapsPoints() {
        // given
        LocalDate day = LocalDate.of(2026, 7, 18);
        given(scoreReader.findRecentScores(STOCK_CODE, 60)).willReturn(List.of(
            Score.of(STOCK_CODE, day.minusDays(1), null, 40.0, 40.0, null, null, null, false),
            Score.of(STOCK_CODE, day, 63.5, 49.5, 56.5, null, Quadrant.TREND_UP_OVERBOUGHT, null, false)));

        // when
        ScoreHistoryResponse response = scoreService.getScoreHistory(STOCK_CODE, 60);

        // then
        assertThat(response.stockCode()).isEqualTo(STOCK_CODE);
        assertThat(response.points()).containsExactly(
            new ScorePointResponse(day.minusDays(1), null, 40.0, null),
            new ScorePointResponse(day, 63.5, 49.5, Quadrant.TREND_UP_OVERBOUGHT.getLabel()));
    }

    @Test
    @DisplayName("[전 상장종목 스코어 상위 N개를 종목명·섹터와 함께 반환한다]")
    void getAllStocksScoreRanking_returnsTopScoresWithStockInfo() {
        // given
        Score score = Score.of(STOCK_CODE, LocalDate.now(), 80.0, 40.0, 90.0,
            null, null, Divergence.of(false, null), false);
        Stock stock = StockFixture.createStock(STOCK_CODE, "삼성전자");
        given(scoreRankingCacheStore.find("all", 0)).willReturn(Optional.empty());
        // 캐시 미스면 limit과 무관하게 항상 캐시 상한(50건, ScoreController의
        // @Max(50)과 맞춘 값)만큼 조회해 캐싱한 뒤 요청받은 limit만큼 자른다
        // (2026-09 성능 감사 - ScoreRankingCacheStore 참고).
        given(scoreReader.findTopScoresOrderByCompositeScoreDesc(0, 50, null, null)).willReturn(List.of(score));
        given(stockMasterService.getStocksByCodesInOrder(List.of(STOCK_CODE))).willReturn(List.of(stock));
        given(dailyPriceReader.findShortHistoryDays(List.of(STOCK_CODE), score.getScoreDate(), 60))
            .willReturn(Map.of(STOCK_CODE, 15));

        // when
        var result = scoreService.getAllStocksScoreRanking(10, "all");

        // then
        assertThat(result).hasSize(1);
        assertThat(result.get(0).stockCode()).isEqualTo(STOCK_CODE);
        assertThat(result.get(0).stockName()).isEqualTo("삼성전자");
        assertThat(result.get(0).compositeScore()).isEqualTo(90.0);
        assertThat(result.get(0).shortHistoryDays()).isEqualTo(15);
        verify(scoreRankingCacheStore).save("all", 0, result);
    }

    @Test
    @DisplayName("[1주 기간 스코어 랭킹은 기간 시작 대비 종합점수 변화량이 큰 순으로 정렬하고 이력 없는 종목은 제외한다]")
    void getScoreChangeRanking_sortsByDeltaAndSkipsNoBaseline() {
        // given: A는 +20, B는 +5, C는 기간 시작 이력 없음
        LocalDate today = LocalDate.of(2026, 10, 1);
        Score latestA = Score.of("A", today, 80.0, 40.0, 80.0, null, null, Divergence.of(false, null), false);
        Score latestB = Score.of("B", today, 80.0, 40.0, 70.0, null, null, Divergence.of(false, null), false);
        Score latestC = Score.of("C", today, 80.0, 40.0, 99.0, null, null, Divergence.of(false, null), false);
        Score baseA = Score.of("A", today.minusDays(7), 50.0, 40.0, 60.0, null, null, Divergence.of(false, null), false);
        Score baseB = Score.of("B", today.minusDays(7), 50.0, 40.0, 65.0, null, null, Divergence.of(false, null), false);
        given(scoreRankingCacheStore.find("all:1w", 0)).willReturn(Optional.empty());
        given(scoreReader.findLatestScoresForNormalization(null)).willReturn(List.of(latestA, latestB, latestC));
        given(scoreReader.findLatestScoresOnOrBefore(List.of("A", "B", "C"), today.minusDays(7)))
            .willReturn(List.of(baseA, baseB));
        given(stockMasterService.getStocksByCodesInOrder(List.of("A", "B"))).willReturn(List.of(
            StockFixture.createStock("A", "에이"), StockFixture.createStock("B", "비")));
        given(dailyPriceReader.findShortHistoryDays(List.of("A", "B"), today, 60)).willReturn(Map.of("B", 33));

        // when
        var result = scoreService.getScoreChangeRanking(1L, false, 0, 10, "all", RankingPeriod.WEEK, null);

        // then
        assertThat(result).extracting(ScoreRankingResponse::stockCode).containsExactly("A", "B");
        assertThat(result.get(0).scoreChange()).isEqualTo(20.0);
        assertThat(result.get(1).scoreChange()).isEqualTo(5.0);
        assertThat(result).extracting(ScoreRankingResponse::shortHistoryDays).containsExactly(null, 33);
        verify(scoreRankingCacheStore).save(eq("all:1w"), eq(0), any());
    }

    // 2026-09 성능 감사 중 curl로 20개 동시 요청을 캐시 비운 직후 쏴서
    // 재현한 캐시 스탬피드(9개가 동시에 DB를 때려 HikariCP active가
    // 풀 전체(10/10)까지 참) - rankingCacheLoadLocks 단일 비행 락으로
    // 수정한 회귀 방지 테스트. Mockito 목은 상태가 없어 save() 호출을
    // AtomicReference에 반영하도록 스텁해야 더블체크 락 안에서 "이미
    // 채워짐"을 실제로 관찰할 수 있다.
    @Test
    @DisplayName("[캐시 미스가 동시에 여러 건 들어와도 DB 조회는 한 번만 실행한다(단일 비행)]")
    void getAllStocksScoreRanking_concurrentCacheMiss_queriesOnlyOnce() throws Exception {
        // given
        Score score = Score.of(STOCK_CODE, LocalDate.now(), 80.0, 40.0, 90.0,
            null, null, Divergence.of(false, null), false);
        Stock stock = StockFixture.createStock(STOCK_CODE, "삼성전자");
        AtomicReference<List<ScoreRankingResponse>> cached = new AtomicReference<>();
        given(scoreRankingCacheStore.find("all", 0))
            .willAnswer(invocation -> Optional.ofNullable(cached.get()));
        willAnswer(invocation -> {
            cached.set(invocation.getArgument(2));
            return null;
        }).given(scoreRankingCacheStore).save(eq("all"), eq(0), any());
        given(scoreReader.findTopScoresOrderByCompositeScoreDesc(0, 50, null, null)).willReturn(List.of(score));
        given(stockMasterService.getStocksByCodesInOrder(List.of(STOCK_CODE))).willReturn(List.of(stock));

        int concurrency = 20;
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        try {
            // when: concurrency개 스레드가 전부 준비될 때까지 기다렸다가
            // 동시에 출발시켜 실제 동시 요청을 재현한다.
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < concurrency; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    scoreService.getAllStocksScoreRanking(10, "all");
                }));
            }
            ready.await();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        // then: 20개 스레드가 동시에 캐시 미스로 진입해도 실제 DB 조회·
        // 캐시 저장은 각각 정확히 1회뿐이다.
        verify(scoreReader, times(1)).findTopScoresOrderByCompositeScoreDesc(0, 50, null, null);
        verify(scoreRankingCacheStore, times(1)).save(eq("all"), eq(0), any());
    }

    @Test
    @DisplayName("[횡단면 정규화는 HTTP 호출 결과를 별도 저장 빈에 위임하고 서비스 자체는 트랜잭션을 열지 않는다]")
    void normalizeCrossSection_delegatesPersistenceWithoutOwnTransaction() throws NoSuchMethodException {
        // given
        Score latest = Score.of(STOCK_CODE, LocalDate.now(), 60.0, 40.0, 50.0, null,
            null, Divergence.of(false, null), false);
        given(scoreReader.findLatestScoresForNormalization(anyList())).willReturn(List.of(latest));
        CrossSectionNormalizeApiResponse response = new CrossSectionNormalizeApiResponse(
            "2026-10-01", "domestic", true,
            List.of(new CrossSectionNormalizeApiResponse.NormalizedItemApiResponse(
                STOCK_CODE, 70.0, 30.0, 55.0)));
        given(pythonEngineClient.normalizeCrossSection(any())).willReturn(response);

        // when
        scoreService.normalizeCrossSection(PeerGroup.DOMESTIC);

        // then: HTTP 응답을 기다리는 동안 DB 커넥션을 쥐지 않도록 쓰기 트랜잭션은
        // 저장 빈(applyNormalization)에만 있어야 한다 - 회귀하면 이 단언이 깨진다.
        verify(scoreAppender).applyNormalization(anyList(), eq(PeerGroup.DOMESTIC), eq(response.items()));
        assertThat(ScoreService.class.getMethod("normalizeCrossSection", PeerGroup.class)
            .isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class)).isFalse();
    }

    @Test
    @DisplayName("[횡단면 정규화: 표본 부족이면 저장을 위임하지 않는다]")
    void normalizeCrossSection_minSampleNotMet_skipsPersistence() {
        // given
        Score latest = Score.of(STOCK_CODE, LocalDate.now(), 60.0, 40.0, 50.0, null,
            null, Divergence.of(false, null), false);
        given(scoreReader.findLatestScoresForNormalization(anyList())).willReturn(List.of(latest));
        given(pythonEngineClient.normalizeCrossSection(any()))
            .willReturn(new CrossSectionNormalizeApiResponse("2026-10-01", "domestic", false, List.of()));

        // when
        scoreService.normalizeCrossSection(PeerGroup.DOMESTIC);

        // then
        verify(scoreAppender, never()).applyNormalization(any(), any(), any());
    }

    @Test
    @DisplayName("[해외 단건 재계산은 해외 가격으로 퀀트 엔진을 호출하고 결과 저장을 위임한다]")
    void recalculateOverseasScore_callsPythonAndDelegatesPersistence() {
        // given
        given(dailyPriceReader.findOverseasByCodesBetweenDesc(
            anyList(), any(), any()))
            .willReturn(List.of(OverseasDailyPriceFixture.createDailyPrice("AAPL", LocalDate.of(2026, 7, 3))));
        ScoreSeriesBatchApiResponse response = new ScoreSeriesBatchApiResponse(List.of(successResponse("AAPL", 77.0)));
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class))).willReturn(response);

        // when
        scoreService.recalculateOverseasScore("AAPL");

        // 고정 시각은 뉴욕 9/30 오전이라 아직 끝나지 않은 9/30 봉은 조회하지 않는다
        verify(dailyPriceReader).findOverseasByCodesBetweenDesc(
            eq(List.of("AAPL")), any(), eq(LocalDate.of(2026, 9, 29)));

        // then
        verify(scoreAppender).saveAll(response.scores());
    }

    @Test
    @DisplayName("[해외 재계산은 대상이 비면 아무것도 호출하지 않고, 가격 이력이 없으면 퀀트 엔진을 호출하지 않는다]")
    void recalculateOverseasScores_emptyOrNoHistory_skips() {
        scoreService.recalculateOverseasScores(List.of());
        verify(dailyPriceReader, never())
            .findOverseasByCodesBetweenDesc(anyList(), any(), any());

        given(dailyPriceReader.findOverseasByCodesBetweenDesc(
            anyList(), any(), any())).willReturn(List.of());
        scoreService.recalculateOverseasScores(List.of("AAPL"));

        verify(pythonEngineClient, never()).calculateScoreSeries(any());
        verify(scoreAppender, never()).saveAll(any());
    }

    @Test
    @DisplayName("[해외 재계산도 청크(100개)를 넘으면 나눠 호출하고 한 청크 실패가 나머지를 막지 않는다]")
    void recalculateOverseasScores_exceedsChunkSize_isolatesFailure() {
        // given: 101개 -> 100 + 1. 첫 청크 실패, 두 번째 청크 성공
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            codes.add("US%03d".formatted(i));
        }
        codes.add("AAPL");
        given(dailyPriceReader.findOverseasByCodesBetweenDesc(
            anyList(), any(), any()))
            .willReturn(List.of(OverseasDailyPriceFixture.createDailyPrice("AAPL", LocalDate.of(2026, 7, 3))));
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class)))
            .willThrow(new ExternalApiException(PythonEngineErrorCode.SCORE_CALCULATION_FAILED))
            .willReturn(new ScoreSeriesBatchApiResponse(List.of(successResponse("AAPL", 70.0))));

        // when
        scoreService.recalculateOverseasScores(codes);

        // then
        verify(pythonEngineClient, times(2)).calculateScoreSeries(any());
        verify(scoreAppender, times(1)).saveAll(any());
    }

    @Test
    @DisplayName("[엔진 응답에서 종목이 누락되면 누락 건수를 메트릭으로 남기고 받은 결과는 그대로 저장한다]")
    void recalculate_missingFromResponse_countsMetricAndStillSaves() {
        // given: 두 종목을 요청했는데 응답엔 한 종목뿐
        given(domesticDailyPriceService.getDailyPrices(anyList(), any(), any()))
            .willReturn(List.of(domesticDailyPrice(STOCK_CODE), domesticDailyPrice("000660")));
        ScoreSeriesBatchApiResponse response =
            new ScoreSeriesBatchApiResponse(List.of(successResponse(STOCK_CODE, 70.0)));
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class))).willReturn(response);

        // when
        scoreService.recalculateDomesticScores(List.of(STOCK_CODE, "000660"));

        // then
        verify(scoreAppender).saveAll(response.scores());
        assertThat(meterRegistry.counter("score.batch.missing-from-response").count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("[스코어 재구성은 국내/해외로 나눠 각자의 가격 소스로 다시 계산하고, 일반 저장이 아니라 from 이후 덮어쓰기로 저장한다]")
    void rebuildScoresFrom_recalculatesSeparately_andOverwrites() {
        // given
        LocalDate from = LocalDate.of(2026, 1, 1);
        given(stockMasterService.getAllListedStocks()).willReturn(List.of(
            StockFixture.createStock(STOCK_CODE, "삼성전자"), StockFixture.createOverseasStock("AAPL", "Apple")));
        given(domesticDailyPriceService.getDailyPrices(anyList(), any(), any()))
            .willReturn(List.of(domesticDailyPrice(STOCK_CODE)));
        given(dailyPriceReader.findOverseasByCodesBetweenDesc(
            anyList(), any(), any())).willReturn(List.of());
        ScoreSeriesBatchApiResponse response =
            new ScoreSeriesBatchApiResponse(List.of(successResponse(STOCK_CODE, 70.0)));
        given(pythonEngineClient.calculateScoreSeries(any(ScoreBatchApiRequest.class))).willReturn(response);

        // when
        scoreService.rebuildScoresFrom(from);

        // then: 국내 가격은 국내 코드만, 해외 가격은 해외 코드만 조회한다
        verify(domesticDailyPriceService).getDailyPrices(eq(List.of(STOCK_CODE)), any(), any());
        verify(scoreAppender).overwriteFrom(response.scores(), from);
        verify(scoreAppender, never()).saveAll(anyList());
        verify(dailyPriceReader)
            .findOverseasByCodesBetweenDesc(eq(List.of("AAPL")), any(), any());
    }

    private Score latestScore(String stockCode, double composite) {
        Score score = Score.of(stockCode, LocalDate.of(2026, 9, 30), 60.0, 40.0, composite, null, null,
            Divergence.of(false, null), false);
        return score;
    }

    private Watchlist watchlistOf(Stock stock) {
        User user = UserFixture.createUser();
        return Watchlist.of(user, stock, WatchlistGroupFixture.createWatchlistGroup(user), 0);
    }

    @Test
    @DisplayName("[대시보드는 관심종목 중 scope에 맞는 종목만 최신 스코어를 조회해 시장 구분·거래대금과 함께 돌려준다]")
    void getDashboardScores_filtersByScope_andMapsOverseasAndLiquidity() {
        // given
        Stock samsung = StockFixture.createStock(STOCK_CODE, "삼성전자");
        Stock apple = StockFixture.createOverseasStock("AAPL", "Apple");
        given(watchlistReader.findAllWithStockByUserId(1L)).willReturn(List.of(watchlistOf(samsung), watchlistOf(apple)));
        given(scoreReader.findLatestScores(anyList()))
            .willAnswer(invocation -> ((List<String>) invocation.getArgument(0)).stream()
                .map(code -> latestScore(code, 80.0)).toList());
        given(stockLiquidityReader.findAllByStockCodes(anyList())).willAnswer(invocation ->
            ((List<String>) invocation.getArgument(0)).stream()
                .map(code -> StockLiquidity.of(code, LocalDate.now(), 3_000_000_000.0, 0, true)).toList());

        // when
        List<ScoreRankingResponse> domestic = scoreService.getDashboardScores(1L, "domestic");
        List<ScoreRankingResponse> overseas = scoreService.getDashboardScores(1L, "overseas");
        List<ScoreRankingResponse> all = scoreService.getDashboardScores(1L, "all");

        // then
        assertThat(domestic).extracting(ScoreRankingResponse::stockCode).containsExactly(STOCK_CODE);
        assertThat(domestic.get(0).overseas()).isFalse();
        assertThat(overseas).extracting(ScoreRankingResponse::stockCode).containsExactly("AAPL");
        assertThat(overseas.get(0).overseas()).isTrue();
        assertThat(overseas.get(0).avgTradingValue()).isEqualTo(3_000_000_000.0);
        assertThat(all).extracting(ScoreRankingResponse::stockCode).containsExactlyInAnyOrder(STOCK_CODE, "AAPL");
    }

    @Test
    @DisplayName("[관심종목이 비어 있으면 대시보드는 빈 목록이다]")
    void getDashboardScores_emptyWatchlist_returnsEmpty() {
        given(watchlistReader.findAllWithStockByUserId(1L)).willReturn(List.of());
        given(scoreReader.findLatestScores(anyList())).willReturn(List.of());
        given(stockLiquidityReader.findAllByStockCodes(anyList())).willReturn(List.of());

        assertThat(scoreService.getDashboardScores(1L, "all")).isEmpty();
    }

    private Score scoreOf(String stockCode, LocalDate date, Quadrant quadrant) {
        return Score.of(stockCode, date, 60.0, 40.0, 50.0, null, quadrant, Divergence.of(false, null), false);
    }

    @Test
    @DisplayName("[관심종목 상태는 산출일별 직전 행의 사분면을 함께 주고, 스코어가 없는 종목도 목록에 남긴다]")
    void getWatchlistStates_returnsPreviousQuadrantPerScoreDate() {
        // given: 국내는 9/30, 해외는 9/29가 최신이고 세 번째 종목은 스코어가 없다
        Stock samsung = StockFixture.createStock(STOCK_CODE, "삼성전자");
        Stock apple = StockFixture.createOverseasStock("AAPL", "Apple");
        Stock newListing = StockFixture.createStock("999999", "신규상장");
        given(watchlistReader.findAllWithStockByUserId(1L))
            .willReturn(List.of(watchlistOf(samsung), watchlistOf(apple), watchlistOf(newListing)));
        given(scoreReader.findLatestScores(List.of(STOCK_CODE, "AAPL", "999999"))).willReturn(List.of(
            scoreOf(STOCK_CODE, LocalDate.of(2026, 9, 30), Quadrant.TREND_UP_OVERSOLD),
            scoreOf("AAPL", LocalDate.of(2026, 9, 29), Quadrant.TREND_DOWN_OVERSOLD)));
        given(scoreReader.findLatestScoresOnOrBefore(List.of(STOCK_CODE), LocalDate.of(2026, 9, 29)))
            .willReturn(List.of(scoreOf(STOCK_CODE, LocalDate.of(2026, 9, 29), Quadrant.TREND_UP_OVERBOUGHT)));
        given(scoreReader.findLatestScoresOnOrBefore(List.of("AAPL"), LocalDate.of(2026, 9, 28)))
            .willReturn(List.of());

        // when
        List<WatchlistStateResponse> states = scoreService.getWatchlistStates(1L, "all");

        // then
        assertThat(states).extracting(WatchlistStateResponse::stockCode).containsExactly(STOCK_CODE, "AAPL", "999999");
        assertThat(states).extracting(WatchlistStateResponse::quadrant)
            .containsExactly("상승추세 눌림목", "낙폭과대·위험", null);
        assertThat(states).extracting(WatchlistStateResponse::previousQuadrant)
            .containsExactly("추세 연장·과열", null, null);
        assertThat(states.get(2).trendScore()).isNull();
    }

    @Test
    @DisplayName("[최신 산출일이 4일보다 오래된 관심종목은 상태만 주고 직전과 비교하지 않는다]")
    void getWatchlistStates_staleScore_hasNoPreviousQuadrant() {
        // given: 오늘은 10/1 - 9/27은 4일 전이라 비교하고, 9/26은 거래정지 등으로 갱신이 멈춘 것으로 본다
        Stock active = StockFixture.createStock(STOCK_CODE, "삼성전자");
        Stock halted = StockFixture.createStock("000001", "거래정지");
        given(watchlistReader.findAllWithStockByUserId(1L))
            .willReturn(List.of(watchlistOf(active), watchlistOf(halted)));
        given(scoreReader.findLatestScores(List.of(STOCK_CODE, "000001"))).willReturn(List.of(
            scoreOf(STOCK_CODE, LocalDate.of(2026, 9, 27), Quadrant.TREND_UP_OVERSOLD),
            scoreOf("000001", LocalDate.of(2026, 9, 26), Quadrant.TREND_DOWN_OVERSOLD)));
        given(scoreReader.findLatestScoresOnOrBefore(List.of(STOCK_CODE), LocalDate.of(2026, 9, 26)))
            .willReturn(List.of(scoreOf(STOCK_CODE, LocalDate.of(2026, 9, 25), Quadrant.TREND_UP_OVERBOUGHT)));

        // when
        List<WatchlistStateResponse> states = scoreService.getWatchlistStates(1L, "all");

        // then
        assertThat(states).extracting(WatchlistStateResponse::quadrant)
            .containsExactly("상승추세 눌림목", "낙폭과대·위험");
        assertThat(states).extracting(WatchlistStateResponse::previousQuadrant)
            .containsExactly("추세 연장·과열", null);
        verify(scoreReader, never()).findLatestScoresOnOrBefore(eq(List.of("000001")), any());
    }

    @Test
    @DisplayName("[관심종목 상태는 scope에 맞는 관심종목만 돌려준다]")
    void getWatchlistStates_filtersByScope() {
        // given
        given(watchlistReader.findAllWithStockByUserId(1L)).willReturn(List.of(
            watchlistOf(StockFixture.createStock(STOCK_CODE, "삼성전자")),
            watchlistOf(StockFixture.createOverseasStock("AAPL", "Apple"))));
        given(scoreReader.findLatestScores(List.of("AAPL"))).willReturn(List.of());

        // when
        List<WatchlistStateResponse> states = scoreService.getWatchlistStates(1L, "overseas");

        // then
        assertThat(states).extracting(WatchlistStateResponse::stockCode).containsExactly("AAPL");
    }

    @Test
    @DisplayName("[사분면을 지정한 전 종목 랭킹은 사분면별 키로 캐싱하고 조회 단계에서 거른다]")
    void getAllStocksScoreRanking_withQuadrant_usesOwnCacheKey() {
        // given
        String cacheScope = "domestic:TREND_DOWN_OVERSOLD";
        given(scoreRankingCacheStore.find(cacheScope, 0)).willReturn(Optional.empty());
        given(scoreReader.findTopScoresOrderByCompositeScoreDesc(
            0, 50, MarketType.domesticValues(), Quadrant.TREND_DOWN_OVERSOLD))
            .willReturn(List.of(scoreOf(STOCK_CODE, LocalDate.of(2026, 9, 30), Quadrant.TREND_DOWN_OVERSOLD)));
        given(stockMasterService.getStocksByCodesInOrder(List.of(STOCK_CODE)))
            .willReturn(List.of(StockFixture.createStock(STOCK_CODE, "삼성전자")));

        // when
        var result = scoreService.getAllStocksScoreRanking(0, 10, "domestic", Quadrant.TREND_DOWN_OVERSOLD);

        // then
        assertThat(result).extracting(ScoreRankingResponse::stockCode).containsExactly(STOCK_CODE);
        verify(scoreRankingCacheStore).save(cacheScope, 0, result);
        verify(scoreRankingCacheStore, never()).find("domestic", 0);
    }

    @Test
    @DisplayName("[더 보기의 두 번째 묶음은 51위부터 조회해 묶음 번호와 함께 캐싱한다]")
    void getAllStocksScoreRanking_secondPage_readsFromFiftyFirst() {
        // given
        given(scoreRankingCacheStore.find("domestic", 1)).willReturn(Optional.empty());
        given(scoreReader.findTopScoresOrderByCompositeScoreDesc(50, 50, MarketType.domesticValues(), null))
            .willReturn(List.of(scoreOf(STOCK_CODE, LocalDate.of(2026, 9, 30), Quadrant.TREND_DOWN_OVERSOLD)));
        given(stockMasterService.getStocksByCodesInOrder(List.of(STOCK_CODE)))
            .willReturn(List.of(StockFixture.createStock(STOCK_CODE, "삼성전자")));

        // when
        var result = scoreService.getAllStocksScoreRanking(1, 50, "domestic", null);

        // then
        assertThat(result).extracting(ScoreRankingResponse::stockCode).containsExactly(STOCK_CODE);
        verify(scoreRankingCacheStore).save("domestic", 1, result);
    }

    @Test
    @DisplayName("[점수 변화 랭킹의 두 번째 묶음은 앞 50종목을 건너뛰고, 변화량이 같으면 종목코드 순이라 묶음끼리 겹치지 않는다]")
    void getScoreChangeRanking_secondPage_continuesWithoutOverlap() {
        // given: 변화량이 모두 같은 60종목. 조회 순서는 종목코드와 반대다
        LocalDate today = LocalDate.of(2026, 10, 1);
        List<String> codes = IntStream.range(0, 60).mapToObj("%06d"::formatted).toList();
        List<Score> latest = codes.stream().sorted(Comparator.reverseOrder())
            .map(code -> Score.of(code, today, 80.0, 40.0, 70.0, null, null, Divergence.of(false, null), false))
            .toList();
        List<Score> base = codes.stream()
            .map(code -> Score.of(
                code, today.minusDays(7), 50.0, 40.0, 60.0, null, null, Divergence.of(false, null), false))
            .toList();
        given(scoreRankingCacheStore.find(eq("all:1w"), anyInt())).willReturn(Optional.empty());
        given(scoreReader.findLatestScoresForNormalization(null)).willReturn(latest);
        given(scoreReader.findLatestScoresOnOrBefore(anyList(), eq(today.minusDays(7)))).willReturn(base);
        given(stockMasterService.getStocksByCodesInOrder(anyList())).willAnswer(invocation ->
            invocation.<List<String>>getArgument(0).stream()
                .map(code -> StockFixture.createStock(code, "종목" + code)).toList());

        // when
        var first = scoreService.getScoreChangeRanking(null, false, 0, 50, "all", RankingPeriod.WEEK, null);
        var second = scoreService.getScoreChangeRanking(null, false, 1, 50, "all", RankingPeriod.WEEK, null);

        // then
        assertThat(first).extracting(ScoreRankingResponse::stockCode).containsExactlyElementsOf(codes.subList(0, 50));
        assertThat(second).extracting(ScoreRankingResponse::stockCode).containsExactlyElementsOf(codes.subList(50, 60));
    }

    @Test
    @DisplayName("[사분면을 지정하면 관심종목 랭킹과 점수 변화 랭킹에서도 그 사분면 종목만 남는다]")
    void watchlistRankings_withQuadrant_keepOnlyMatchingStocks() {
        // given
        Stock samsung = StockFixture.createStock(STOCK_CODE, "삼성전자");
        Stock hynix = StockFixture.createStock("000660", "SK하이닉스");
        given(watchlistReader.findAllWithStockByUserId(1L)).willReturn(List.of(watchlistOf(samsung), watchlistOf(hynix)));
        LocalDate day = LocalDate.of(2026, 9, 30);
        given(scoreReader.findLatestScores(anyList())).willReturn(List.of(
            scoreOf(STOCK_CODE, day, Quadrant.TREND_UP_OVERSOLD), scoreOf("000660", day, Quadrant.TREND_UP_OVERBOUGHT)));
        given(scoreReader.findLatestScoresOnOrBefore(List.of("000660"), day.minusDays(7)))
            .willReturn(List.of(scoreOf("000660", day.minusDays(7), Quadrant.TREND_UP_OVERSOLD)));
        given(stockMasterService.getStocksByCodesInOrder(List.of("000660"))).willReturn(List.of(hynix));

        // when & then
        assertThat(scoreService.getDashboardScores(1L, "all", Quadrant.TREND_UP_OVERBOUGHT))
            .extracting(ScoreRankingResponse::stockCode).containsExactly("000660");
        assertThat(scoreService.getScoreChangeRanking(
            1L, true, 0, 10, "all", RankingPeriod.WEEK, Quadrant.TREND_UP_OVERBOUGHT))
            .extracting(ScoreRankingResponse::stockCode).containsExactly("000660");
    }

    @Test
    @DisplayName("[관심종목 점수 변화 랭킹은 scope에 맞는 관심종목만 대상으로 캐시 없이 계산한다]")
    void getScoreChangeRanking_watchlistOnly_filtersByScopeWithoutCache() {
        // given: 관심종목은 국내/해외 하나씩, scope는 domestic
        Stock samsung = StockFixture.createStock(STOCK_CODE, "삼성전자");
        Stock apple = StockFixture.createOverseasStock("AAPL", "Apple");
        given(watchlistReader.findAllWithStockByUserId(1L)).willReturn(List.of(watchlistOf(samsung), watchlistOf(apple)));
        Score latest = latestScore(STOCK_CODE, 80.0);
        Score base = Score.of(STOCK_CODE, LocalDate.of(2026, 9, 23), 50.0, 40.0, 60.0, null, null,
            Divergence.of(false, null), false);
        given(scoreReader.findLatestScores(List.of(STOCK_CODE))).willReturn(List.of(latest));
        given(scoreReader.findLatestScoresOnOrBefore(List.of(STOCK_CODE), LocalDate.of(2026, 9, 23)))
            .willReturn(List.of(base));
        given(stockMasterService.getStocksByCodesInOrder(List.of(STOCK_CODE))).willReturn(List.of(samsung));

        // when
        var result = scoreService.getScoreChangeRanking(1L, true, 0, 10, "domestic", RankingPeriod.WEEK, null);

        // then
        assertThat(result).extracting(ScoreRankingResponse::stockCode).containsExactly(STOCK_CODE);
        assertThat(result.get(0).scoreChange()).isEqualTo(20.0);
        verify(scoreRankingCacheStore, never()).find(anyString());
        verify(scoreRankingCacheStore, never()).save(anyString(), any());
    }

    @Test
    @DisplayName("[관심종목 점수 변화 랭킹 - 대상 스코어가 없으면 빈 목록이다]")
    void getScoreChangeRanking_watchlistOnly_noScores_returnsEmpty() {
        given(watchlistReader.findAllWithStockByUserId(1L)).willReturn(List.of());
        given(scoreReader.findLatestScores(List.of())).willReturn(List.of());

        assertThat(scoreService.getScoreChangeRanking(1L, true, 0, 10, "all", RankingPeriod.WEEK, null)).isEmpty();
    }

    @Test
    @DisplayName("[점수 변화 랭킹 - 종목 마스터에서 사라진 종목은 건너뛴다]")
    void getScoreChangeRanking_stockMissingFromMaster_isSkipped() {
        given(watchlistReader.findAllWithStockByUserId(1L))
            .willReturn(List.of(watchlistOf(StockFixture.createStock(STOCK_CODE, "삼성전자"))));
        Score base = Score.of(STOCK_CODE, LocalDate.of(2026, 9, 23), 50.0, 40.0, 60.0, null, null,
            Divergence.of(false, null), false);
        given(scoreReader.findLatestScores(List.of(STOCK_CODE))).willReturn(List.of(latestScore(STOCK_CODE, 80.0)));
        given(scoreReader.findLatestScoresOnOrBefore(List.of(STOCK_CODE), LocalDate.of(2026, 9, 23)))
            .willReturn(List.of(base));
        given(stockMasterService.getStocksByCodesInOrder(List.of(STOCK_CODE))).willReturn(List.of());

        assertThat(scoreService.getScoreChangeRanking(1L, true, 0, 10, "all", RankingPeriod.WEEK, null)).isEmpty();
    }

    @Test
    @DisplayName("[종합점수 랭킹 - 종목 마스터에 없는 종목은 NPE 없이 건너뛴다]")
    void getAllStocksScoreRanking_stockMissingFromMaster_isSkipped() {
        given(scoreRankingCacheStore.find("all", 0)).willReturn(Optional.empty());
        given(scoreReader.findTopScoresOrderByCompositeScoreDesc(0, 50, null, null))
            .willReturn(List.of(latestScore(STOCK_CODE, 90.0)));
        given(stockMasterService.getStocksByCodesInOrder(List.of(STOCK_CODE))).willReturn(List.of());

        assertThat(scoreService.getAllStocksScoreRanking(10, "all")).isEmpty();
    }

    @Test
    @DisplayName("[횡단면 정규화 - 대상 스코어가 하나도 없으면 퀀트 엔진을 호출하지 않는다]")
    void normalizeCrossSection_noLatestScores_skipsEngineCall() {
        given(scoreReader.findLatestScoresForNormalization(anyList())).willReturn(List.of());

        scoreService.normalizeCrossSection(PeerGroup.OVERSEAS);

        verify(pythonEngineClient, never()).normalizeCrossSection(any());
        verify(scoreAppender, never()).applyNormalization(any(), any(), any());
    }

    private DomesticDailyPrice domesticDailyPrice(LocalDate tradeDate) {
        return DomesticDailyPrice.of(STOCK_CODE, tradeDate, 70000L, 71000L, 69000L, 70500L, 1000000L);
    }

    private DomesticDailyPrice domesticDailyPrice(String stockCode) {
        return DomesticDailyPrice.of(stockCode, LocalDate.of(2026, 7, 3),
            70000L, 71000L, 69000L, 70500L, 1000000L);
    }

    private StockScoreSeriesApiResponse successResponse(String stockCode, double compositeScore) {
        DailyScoreSeriesApiResponse dailyScore = new DailyScoreSeriesApiResponse(
            LocalDate.now().toString(), 70.0, 50.0, compositeScore, "A", "trend_up_oversold",
            new DivergenceApiResponse(false, null), false);
        return new StockScoreSeriesApiResponse(stockCode, List.of(dailyScore));
    }
}
