package com.quantlime.score.service;

import com.quantlime.common.exception.NotFoundException;
import com.quantlime.infra.python.dto.CrossSectionNormalizeApiResponse.NormalizedItemApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.StockScoreSeriesApiResponse;
import com.quantlime.market.domain.RankingPeriod;
import com.quantlime.price.domain.DomesticDailyPrice;
import com.quantlime.price.domain.OverseasDailyPrice;
import com.quantlime.price.domain.StockLiquidity;
import com.quantlime.price.implement.DailyPriceReader;
import com.quantlime.price.implement.StockLiquidityReader;
import com.quantlime.price.service.DomesticDailyPriceService;
import com.quantlime.price.util.OverseasTradingDayPolicy;
import com.quantlime.score.cache.ScoreRankingCacheStore;
import com.quantlime.score.domain.PeerGroup;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.domain.Score;
import com.quantlime.score.dto.mapper.ScoreMapper;
import com.quantlime.score.dto.response.ScoreHistoryResponse;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import com.quantlime.score.dto.response.ScoreResponse;
import com.quantlime.score.dto.response.WatchlistStateResponse;
import com.quantlime.score.exception.ScoreErrorCode;
import com.quantlime.score.implement.ScoreAppender;
import com.quantlime.score.implement.ScoreEngineProcessor;
import com.quantlime.score.implement.ScoreReader;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.dto.mapper.StockMapper;
import com.quantlime.stock.service.StockMasterService;
import com.quantlime.watchlist.domain.Watchlist;
import com.quantlime.watchlist.implement.WatchlistReader;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관심 종목의 OHLCV 이력을 퀀트 엔진(Python)에 넘겨 스코어를 계산·영속화한다.
 *
 * <p>Python 엔진 호출이 실패하면 이번 재계산만 건너뛰고 기존에 저장된 최신
 * 스코어 행은 그대로 남는다 - 별도의 캐시 계층 없이 "직전 이력이 곧 fallback"이
 * 되는 구조(CLAUDE.md §10). 호출 실패 시의 격리(로그만 남기고 흐름은 계속)는
 * 이 서비스를 부르는 쪽(WatchlistService, 스케줄러)의 책임이다.
 *
 * <p>OHLCV 조회 + 퀀트 엔진 HTTP 호출은 트랜잭션 밖에서 수행한다. 저장만
 * {@link ScoreAppender}의 별도 트랜잭션으로 처리해, 외부 호출 왕복
 * 시간 동안 DB 커넥션을 붙잡지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScoreService {

    private static final int OHLCV_LOOKBACK_DAYS = 730;
    // ScoreController.getDashboardScores의 @Max(50) limit 상한과 반드시
    // 같은 값이어야 한다 - 이보다 작으면 그 값을 넘는 limit 요청이 캐시된
    // 것보다 더 많은 행을 요구해 항상 미스가 나고, 클 필요는 없다(그 이상
    // 요청 자체가 컨트롤러에서 막힘).
    // 더 보기의 한 묶음 크기이기도 하다.
    private static final int MAX_CACHEABLE_RANKING_SIZE = 50;
    // 전종목(약 2,700개)을 한 요청에 다 넣으면 퀀트 엔진에 보내는 JSON
    // 페이로드가 지나치게 커진다(종목당 최대 730일 OHLCV) - 청크로 나눠
    // 순차 호출하고, 한 청크가 실패해도 나머지 청크는 계속 진행한다
    // (OhlcvCollectorScheduler의 종목별 try-catch와 동일한 격리 원칙).
    private static final int SCORE_BATCH_CHUNK_SIZE = 100;
    // 최신 산출일이 이보다 오래된 종목(거래정지·상장폐지 등)은 직전 상태와 비교하지 않는다 - 묵은 변화가 홈 카드
    // 맨 앞에 계속 남는다. QuadrantChangeAlertService.MAX_STALENESS_DAYS와 같은 값으로 유지할 것.
    private static final int STATE_CHANGE_MAX_STALENESS_DAYS = 4;

    // 일봉이 이보다 적은 종목은 점수 옆에 '이력 짧음'을 표시한다(2026-12-23 확정).
    private static final int SHORT_HISTORY_DAYS = 60;

    private final DomesticDailyPriceService domesticDailyPriceService;
    private final DailyPriceReader dailyPriceReader;
    private final ScoreEngineProcessor scoreEngineProcessor;
    private final ScoreAppender scoreAppender;
    private final ScoreReader scoreReader;
    private final StockLiquidityReader stockLiquidityReader;
    private final WatchlistReader watchlistReader;
    private final StockMasterService stockMasterService;
    private final ScoreRankingCacheStore scoreRankingCacheStore;
    private final Clock clock;
    // getAllStocksScoreRanking의 캐시 미스 시 scope별 단일 비행(single-flight)
    // 락 - 2026-09 성능 감사 중 k6 없이 curl 동시 호출로 재현: 배치가 캐시
    // 3개 키를 한꺼번에 비우는 순간 동시 접속자 수만큼 DB 쿼리가 같이
    // 발사돼(20개 동시 요청 중 9개가 캐시 미스로 동시 진입, HikariCP
    // active가 풀 전체(10/10)까지 차고 pending도 발생하는 걸 실측으로
    // 확인) 캐싱을 도입한 취지 자체가 무너지는 구조였다. scope는
    // all/domestic/overseas 3종으로 고정돼 있어 맵이 무한정 커질 위험은
    // 없다. StockSearchCache.ensureWarm()과 동일한 더블체크 락 패턴 -
    // 인스턴스가 1대뿐인 현재 배포 구성(SRE.md "4. 수평 확장" 참고)을
    // 전제로 JVM 로컬 락만으로 충분하다고 판단했다(여러 인스턴스로
    // 늘어나면 RedisLockService 기반으로 재검토 필요).
    private final ConcurrentHashMap<String, Object> rankingCacheLoadLocks = new ConcurrentHashMap<>();

    public void recalculateDomesticScore(String stockCode) {
        recalculateDomesticScoresChunk(List.of(stockCode));
    }

    /** {@link #recalculateDomesticScore} 해외 버전 - 가격 fan-out 컨슈머(2026-09-24) 전용 단건 진입점. */
    public void recalculateOverseasScore(String stockCode) {
        recalculateOverseasScoresChunk(List.of(stockCode));
    }

    // 관심종목만이 아니라 전 상장종목을 대상으로 계산한다(2026-07-16 -
    // 이전엔 관심종목만 계산해 등록 안 한 종목은 스코어 자체가 없었음).
    // 일봉 마감 기준 지표라 매일 배치 한 번이면 충분하다(OhlcvCollectorScheduler
    // 참고, 하루 한 번 16:00 실행).
    public void recalculateAllListedScores() {
        List<String> stockCodes = stockMasterService.getAllListedStocks().stream()
            .map(Stock::getStockCode)
            .toList();
        recalculateDomesticScores(stockCodes);
    }

    /**
     * 전달된 종목들만 청크 단위로 재계산한다 - {@code recalculateAllListedScores}처럼
     * 전종목을 매번 무조건 다시 계산하는 대신, 호출측(MarketDataRefreshService 등)이
     * 실제로 갱신이 필요한 종목만 걸러서 넘기면 같은 배치/격리 로직을 그대로
     * 재사용할 수 있다.
     */
    public void recalculateDomesticScores(List<String> stockCodes) {
        if (stockCodes.isEmpty()) {
            log.debug("스코어 재계산 스킵: 대상 종목 없음");
            return;
        }

        List<List<String>> chunks = partition(stockCodes, SCORE_BATCH_CHUNK_SIZE);
        log.info("스코어 재계산 시작: 대상종목수={}, 청크수={}", stockCodes.size(), chunks.size());
        int chunkIndex = 0;
        for (List<String> chunk : chunks) {
            chunkIndex++;
            try {
                recalculateDomesticScoresChunk(chunk);
            } catch (Exception e) {
                log.error("스코어 재계산 청크 실패(다음 청크는 계속 진행): chunkIndex={}/{}, error={}",
                    chunkIndex, chunks.size(), e.getMessage(), e);
            }
        }
        log.info("스코어 재계산 완료: 총 {}개 청크", chunks.size());
    }

    /**
     * 해외종목 버전 - OHLCV를 {@code overseas_daily_price}에서 조회하는 것만
     * 다르고, 청크/격리/영속화 로직은 {@link #recalculateDomesticScores}와 동일하다
     * (PriceGapFillService의 국내/해외 분리 패턴과 동일한 이유).
     */
    public void recalculateOverseasScores(List<String> stockCodes) {
        if (stockCodes.isEmpty()) {
            log.debug("해외 스코어 재계산 스킵: 대상 종목 없음");
            return;
        }

        List<List<String>> chunks = partition(stockCodes, SCORE_BATCH_CHUNK_SIZE);
        log.info("해외 스코어 재계산 시작: 대상종목수={}, 청크수={}", stockCodes.size(), chunks.size());
        int chunkIndex = 0;
        for (List<String> chunk : chunks) {
            chunkIndex++;
            try {
                recalculateOverseasScoresChunk(chunk);
            } catch (Exception e) {
                log.error("해외 스코어 재계산 청크 실패(다음 청크는 계속 진행): chunkIndex={}/{}, error={}",
                    chunkIndex, chunks.size(), e.getMessage(), e);
            }
        }
        log.info("해외 스코어 재계산 완료: 총 {}개 청크", chunks.size());
    }

    /**
     * 가격이 소급 복구되거나 점수 공식이 바뀐 뒤 과거 스코어를 다시 만드는 일회성 트리거 - 전 상장종목을 다시 계산해
     * from 이후를 덮어쓴다({@link ScoreAppender#overwriteFrom}). {@code Score}엔 score_version이 없고 일반 저장은
     * "재확정 윈도우 밖 과거는 존재하면 스킵"이라, 재계산만으로는 그보다 오래된 스코어가 그대로 남는다.
     *
     * <p>국내/해외 분리는 {@link com.quantlime.market.service.MarketDataRefreshService#refreshAll}
     * 과 동일한 필터를 쓴다 - 레거시 {@link #recalculateAllListedScores}는
     * 시장 구분 없이 전부 {@link #recalculateDomesticScores}로 보내 해외
     * 종목엔 애초에 맞지 않으므로 여기서는 쓰지 않는다.
     */
    public void rebuildScoresFrom(LocalDate from) {
        List<Stock> stocks = stockMasterService.getAllListedStocks();
        List<String> domesticCodes = stocks.stream()
            .filter(stock -> stock.getMarketType().isDomestic())
            .map(Stock::getStockCode)
            .toList();
        List<String> overseasCodes = stocks.stream()
            .filter(stock -> !stock.getMarketType().isDomestic())
            .map(Stock::getStockCode)
            .toList();

        rebuildInChunks(domesticCodes, chunk -> rebuildDomesticScoresChunk(chunk, from));
        rebuildInChunks(overseasCodes, chunk -> rebuildOverseasScoresChunk(chunk, from));
        log.info("스코어 재구성 완료: from={}, 국내={}종목, 해외={}종목",
            from, domesticCodes.size(), overseasCodes.size());
    }

    private static void rebuildInChunks(List<String> stockCodes, Consumer<List<String>> rebuildChunk) {
        for (List<String> chunk : partition(stockCodes, SCORE_BATCH_CHUNK_SIZE)) {
            try {
                rebuildChunk.accept(chunk);
            } catch (Exception e) {
                log.error("스코어 재구성 청크 실패(다음 청크는 계속 진행): 첫 종목={}, error={}",
                    chunk.get(0), e.getMessage(), e);
            }
        }
    }

    private static List<List<String>> partition(List<String> list, int size) {
        List<List<String>> chunks = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size) {
            chunks.add(list.subList(i, Math.min(i + size, list.size())));
        }
        return chunks;
    }

    @Transactional(readOnly = true)
    public ScoreResponse getScore(String stockCode) {
        Score score = scoreReader.findTopByStockCodeOrderByScoreDateDesc(stockCode)
            .orElseThrow(() -> new NotFoundException(ScoreErrorCode.NOT_FOUND_SCORE));
        return ScoreMapper.toScoreResponse(score, shortHistoryDaysByStockCode(List.of(score)).get(stockCode));
    }

    /** {@code days}는 달력일이 아니라 산출일(거래일) 수다. 이력이 없으면 빈 목록을 준다. */
    @Transactional(readOnly = true)
    public ScoreHistoryResponse getScoreHistory(String stockCode, int days) {
        return ScoreMapper.toScoreHistoryResponse(stockCode, scoreReader.findRecentScores(stockCode, days));
    }

    @Transactional(readOnly = true)
    public List<ScoreRankingResponse> getDashboardScores(Long userId, String scope) {
        return getDashboardScores(userId, scope, null);
    }

    @Transactional(readOnly = true)
    public List<ScoreRankingResponse> getDashboardScores(Long userId, String scope, @Nullable Quadrant quadrant) {
        List<Watchlist> watchlist = watchlistReader.findAllWithStockByUserId(userId);
        Map<String, Stock> stockByCode = watchlist.stream()
            .map(Watchlist::getStock)
            .filter(stock -> matchesScope(stock.getMarketType(), scope))
            .collect(Collectors.toMap(Stock::getStockCode, stock -> stock));

        List<Score> latestScores = scoreReader
            .findLatestScores(
                stockByCode.keySet().stream().toList());
        Map<String, Double> avgTradingValueByCode = avgTradingValueByStockCode(stockByCode.keySet());
        Map<String, Integer> shortHistoryDaysByCode = shortHistoryDaysByStockCode(latestScores);

        return latestScores.stream()
            .filter(score -> matchesQuadrant(score, quadrant))
            .map(score -> {
                Stock stock = Objects.requireNonNull(stockByCode.get(score.getStockCode()));
                return ScoreMapper.toScoreRankingResponse(
                    score, stock.getDisplayName(), stock.getSector(), StockMapper.toLogoUrl(stock),
                    !stock.getMarketType().isDomestic(),
                    avgTradingValueByCode.get(score.getStockCode()),
                    shortHistoryDaysByCode.get(score.getStockCode()));
            })
            .toList();
    }

    /**
     * 홈 "내 관심종목" 카드용 - 관심종목마다 최신 스코어의 사분면과 직전 산출일의 사분면을 돌려준다.
     * 랭킹과 달리 스코어가 아직 없는 종목도 목록에 남긴다. 순서는 관심종목 조회 순서 그대로다.
     */
    @Transactional(readOnly = true)
    public List<WatchlistStateResponse> getWatchlistStates(Long userId, String scope) {
        List<Stock> stocks = watchlistReader.findAllWithStockByUserId(userId).stream()
            .map(Watchlist::getStock)
            .filter(stock -> matchesScope(stock.getMarketType(), scope))
            .toList();
        List<Score> latestScores = scoreReader.findLatestScores(stocks.stream().map(Stock::getStockCode).toList());
        Map<String, Score> latestByCode = latestScores.stream()
            .collect(Collectors.toMap(Score::getStockCode, Function.identity(), (a, b) -> a));
        Map<String, Score> previousByCode = findPreviousScores(latestScores);

        return stocks.stream()
            .map(stock -> ScoreMapper.toWatchlistStateResponse(
                stock.getStockCode(), stock.getDisplayName(),
                latestByCode.get(stock.getStockCode()), previousByCode.get(stock.getStockCode())))
            .toList();
    }

    // 종목군마다 최신 산출일이 다를 수 있어(국내는 당일, 해외는 전 미국 거래일) 산출일별로 묶어 그 전날 이전의
    // 최신 행을 찾는다 - 산출일이 오래된 종목을 빼는 것까지 사분면 변화 알림(QuadrantChangeAlertService)과 같은 기준이다.
    private Map<String, Score> findPreviousScores(List<Score> latestScores) {
        LocalDate oldestAllowed = LocalDate.now(clock).minusDays(STATE_CHANGE_MAX_STALENESS_DAYS);
        return latestScores.stream()
            .filter(score -> !score.getScoreDate().isBefore(oldestAllowed))
            .collect(Collectors.groupingBy(Score::getScoreDate,
                Collectors.mapping(Score::getStockCode, Collectors.toList())))
            .entrySet().stream()
            .flatMap(entry -> scoreReader
                .findLatestScoresOnOrBefore(entry.getValue(), entry.getKey().minusDays(1)).stream())
            .collect(Collectors.toMap(Score::getStockCode, Function.identity(), (a, b) -> a));
    }

    // "실시간 랭킹" 스코어 탭의 "전체" 토글 - 관심종목 여부와 무관하게 전
    // 상장종목 중 상위 N개(2026-07-18, 관심종목만/전체 토글로 /dashboard
    // 별도 페이지를 대체).
    //
    // 2026-09 성능 감사부터 Redis에 scope별 상위 MAX_CACHEABLE_RANKING_SIZE건을
    // 통째로 캐싱한다(ScoreRankingCacheStore 참고) - 배치가 하루 2회만
    // 데이터를 바꾸는데 매 요청마다 eligibleStockCodes 조인 + 전종목 IN절
    // 정렬 쿼리를 다시 도는 게 낭비였다. 캐시 미스일 때만 DB를 조회하고,
    // limit과 무관하게 항상 상한만큼 계산해 캐싱한 뒤 요청받은 limit만큼
    // 잘라 반환한다(그래야 limit이 다른 후속 요청도 캐시를 재사용한다).
    @Transactional(readOnly = true)
    public List<ScoreRankingResponse> getAllStocksScoreRanking(int limit, String scope) {
        return getAllStocksScoreRanking(0, limit, scope, null);
    }

    /**
     * {@code quadrant}를 지정하면 전 종목 중 그 사분면에 있는 종목의 상위 N개를 준다(상위 50개 안에서 거르는 것이 아니다).
     * {@code page}는 순위를 50개씩 나눈 묶음 번호(0부터)이고, {@code limit}은 그 묶음에서 앞의 몇 개를 줄지다.
     */
    @Transactional(readOnly = true)
    public List<ScoreRankingResponse> getAllStocksScoreRanking(
        int page, int limit, String scope, @Nullable Quadrant quadrant) {
        String cacheScope = ScoreRankingCacheStore.quadrantScope(scope, quadrant);
        List<ScoreRankingResponse> ranking = scoreRankingCacheStore.find(cacheScope, page).orElse(null);
        if (ranking == null) {
            // 캐시 히트 경로는 락을 타지 않는다(대다수 요청이 여기서 끝남) -
            // 미스일 때만 scope별 락으로 단일 비행을 강제한다.
            Object lock = rankingCacheLoadLocks.computeIfAbsent(cacheScope, key -> new Object());
            synchronized (lock) {
                // 락 대기 중 다른 스레드가 이미 채웠을 수 있다(더블체크).
                ranking = scoreRankingCacheStore.find(cacheScope, page).orElse(null);
                if (ranking == null) {
                    ranking = queryAllStocksScoreRanking(page, scope, quadrant);
                    scoreRankingCacheStore.save(cacheScope, page, ranking);
                }
            }
        }
        return ranking.size() > limit ? ranking.subList(0, limit) : ranking;
    }

    /**
     * 랭킹 기간(1주/1개월 등) 정렬 - "기간 시작 대비 종합점수(원점수) 변화량"
     * 내림차순(2026-10-01 결정). 기간 시작 시점 이전 스코어 이력이 없는 신규
     * 종목은 비교 대상이 없어 제외된다. 관심종목 경로는 종목 수가 작아 캐시
     * 없이 계산하고, 전체 경로는 scope+기간별로 Redis에 캐싱한다.
     */
    @Transactional(readOnly = true)
    public List<ScoreRankingResponse> getScoreChangeRanking(
        Long userId, boolean watchlistOnly, int page, int limit, String scope, RankingPeriod period,
        @Nullable Quadrant quadrant) {
        if (watchlistOnly) {
            List<String> codes = watchlistReader.findAllWithStockByUserId(userId).stream()
                .map(Watchlist::getStock)
                .filter(stock -> matchesScope(stock.getMarketType(), scope))
                .map(Stock::getStockCode)
                .toList();
            List<Score> latest = scoreReader.findLatestScores(codes).stream()
                .filter(score -> matchesQuadrant(score, quadrant))
                .toList();
            return buildScoreChangeRanking(latest, page, limit, period);
        }

        String cacheScope = ScoreRankingCacheStore.quadrantScope(
            ScoreRankingCacheStore.changeScope(scope, period), quadrant);
        List<ScoreRankingResponse> ranking = scoreRankingCacheStore.find(cacheScope, page).orElse(null);
        if (ranking == null) {
            Object lock = rankingCacheLoadLocks.computeIfAbsent(cacheScope, key -> new Object());
            synchronized (lock) {
                ranking = scoreRankingCacheStore.find(cacheScope, page).orElse(null);
                if (ranking == null) {
                    List<Score> latest = scoreReader.findLatestScoresForNormalization(scopeToMarketTypes(scope))
                        .stream()
                        .filter(score -> matchesQuadrant(score, quadrant))
                        .toList();
                    ranking = buildScoreChangeRanking(latest, page, MAX_CACHEABLE_RANKING_SIZE, period);
                    scoreRankingCacheStore.save(cacheScope, page, ranking);
                }
            }
        }
        return ranking.size() > limit ? ranking.subList(0, limit) : ranking;
    }

    private List<ScoreRankingResponse> buildScoreChangeRanking(
        List<Score> latestScores, int page, int limit, RankingPeriod period) {
        if (latestScores.isEmpty()) {
            return List.of();
        }
        LocalDate latestDate = latestScores.stream().map(Score::getScoreDate).max(Comparator.naturalOrder()).orElseThrow();
        LocalDate baselineDate = latestDate.minusDays(period.getDays());
        List<String> codes = latestScores.stream().map(Score::getStockCode).toList();
        Map<String, Score> baselineByCode = scoreReader.findLatestScoresOnOrBefore(codes, baselineDate).stream()
            .collect(Collectors.toMap(Score::getStockCode, Function.identity(), (a, b) -> a));

        record Change(Score score, double delta) {
        }
        List<Change> top = latestScores.stream()
            .map(latest -> {
                Score base = baselineByCode.get(latest.getStockCode());
                if (base == null || latest.getCompositeScore() == null || base.getCompositeScore() == null
                    || !base.getScoreDate().isBefore(latest.getScoreDate())) {
                    return null;
                }
                return new Change(latest, latest.getCompositeScore() - base.getCompositeScore());
            })
            .filter(Objects::nonNull)
            // 변화량이 같은 종목의 순서가 바뀌면 묶음 사이에 중복·누락이 생긴다.
            .sorted(Comparator.comparingDouble(Change::delta).reversed()
                .thenComparing(change -> change.score().getStockCode()))
            .skip((long) page * MAX_CACHEABLE_RANKING_SIZE)
            .limit(limit)
            .toList();

        List<String> topCodes = top.stream().map(change -> change.score().getStockCode()).toList();
        Map<String, Stock> stockByCode = stockMasterService.getStocksByCodesInOrder(topCodes).stream()
            .collect(Collectors.toMap(Stock::getStockCode, stock -> stock));
        Map<String, Double> avgTradingValueByCode = avgTradingValueByStockCode(stockByCode.keySet());
        Map<String, Integer> shortHistoryDaysByCode =
            shortHistoryDaysByStockCode(top.stream().map(Change::score).toList());

        return top.stream()
            .map(change -> {
                Stock stock = stockByCode.get(change.score().getStockCode());
                if (stock == null) {
                    return null;
                }
                return ScoreMapper.toScoreRankingResponse(
                    change.score(), stock.getDisplayName(), stock.getSector(), StockMapper.toLogoUrl(stock),
                    !stock.getMarketType().isDomestic(),
                    avgTradingValueByCode.get(change.score().getStockCode()),
                    change.delta(),
                    shortHistoryDaysByCode.get(change.score().getStockCode()));
            })
            .filter(Objects::nonNull)
            .toList();
    }

    private List<ScoreRankingResponse> queryAllStocksScoreRanking(int page, String scope, @Nullable Quadrant quadrant) {
        List<Score> latestScores = scoreReader
            .findTopScoresOrderByCompositeScoreDesc(
                page * MAX_CACHEABLE_RANKING_SIZE, MAX_CACHEABLE_RANKING_SIZE, scopeToMarketTypes(scope), quadrant);
        List<String> stockCodes = latestScores.stream().map(Score::getStockCode).toList();
        Map<String, Stock> stockByCode = stockMasterService.getStocksByCodesInOrder(stockCodes).stream()
            .collect(Collectors.toMap(Stock::getStockCode, stock -> stock));
        Map<String, Double> avgTradingValueByCode = avgTradingValueByStockCode(stockByCode.keySet());
        Map<String, Integer> shortHistoryDaysByCode = shortHistoryDaysByStockCode(latestScores);

        // getStocksByCodesInOrder는 stock 테이블에 없는 코드를 조용히 버린다
        // (StockMasterService 주석 참고) - 쿼리 자체가 이제 stock을 이너
        // 조인해 걸러진 코드만 반환하므로 실제로는 항상 채워져 있어야
        // 하지만, 그 전제가 깨지는 경우(레이스 컨디션 등)에 대비해 방어적으로
        // null을 건너뛴다(2026-09 감사 세션 - 예전엔 stock이 null이면
        // getDisplayName() 호출에서 그대로 NPE가 났다).
        return latestScores.stream()
            .map(score -> {
                Stock stock = stockByCode.get(score.getStockCode());
                if (stock == null) {
                    log.warn("스코어 랭킹 종목 조회 실패(stock 테이블에 없음), 건너뜀: stockCode={}",
                        score.getStockCode());
                    return null;
                }
                return ScoreMapper.toScoreRankingResponse(
                    score, stock.getDisplayName(), stock.getSector(), StockMapper.toLogoUrl(stock),
                    !stock.getMarketType().isDomestic(),
                    avgTradingValueByCode.get(score.getStockCode()),
                    shortHistoryDaysByCode.get(score.getStockCode()));
            })
            .filter(Objects::nonNull)
            .toList();
    }

    private Map<String, Double> avgTradingValueByStockCode(Collection<String> stockCodes) {
        return stockLiquidityReader.findAllByStockCodes(List.copyOf(stockCodes)).stream()
            .collect(Collectors.toMap(StockLiquidity::getStockCode, StockLiquidity::getAvgTradingValue20d));
    }

    // 해외 당일 봉처럼 아직 점수에 쓰지 않은 일봉은 세지 않도록 가장 늦은 산출일까지만 센다.
    private Map<String, Integer> shortHistoryDaysByStockCode(List<Score> scores) {
        return scores.stream().map(Score::getScoreDate).max(Comparator.naturalOrder())
            .map(until -> dailyPriceReader.findShortHistoryDays(
                scores.stream().map(Score::getStockCode).toList(), until, SHORT_HISTORY_DAYS))
            .orElse(Map.of());
    }

    /**
     * {@code peerGroup}(국내 또는 해외) 안에서 상장·가격지원·유동성 조건을
     * 만족하는 종목들의 최신 절대 서브스코어를 quant-engine에 넘겨 횡단면
     * 백분위(랭킹 정렬 전용)를 받고, 각 종목의 최신 {@link Score} 행에
     * 반영한다. 이 메서드 자체는 트랜잭션을 만들지 않는다 -
     * 조회(리포지토리 자체 트랜잭션) → quant-engine HTTP 호출 → 저장({@link
     * ScoreAppender#applyNormalization}, 짧은 쓰기 트랜잭션)을
     * 분리해, HTTP 응답을 기다리는 동안 DB 커넥션을 붙잡지 않는다. 등급(grade)은 이 경로와 무관하다 - 원점수 계산
     * ({@link #recalculateDomesticScores}/{@link #recalculateOverseasScores})
     * 시점에 quant-engine이 절대점수 기준으로 이미 매겨 저장했으므로, 이
     * 메서드가 실행되지 않거나 늦어져도 등급은 항상 최신 상태다.
     *
     * <p>표본이 quant-engine의 최소 기준(MIN_STOCKS_PER_DATE) 미만이면
     * {@code minSampleMet=false}로 아무것도 반영하지 않는다 - 그 날짜의
     * 횡단면 순위 자체가 불안정하기 때문(calculator/normalization.py 참고).
     */
    public void normalizeCrossSection(PeerGroup peerGroup) {
        List<MarketType> marketTypes = peerGroup == PeerGroup.DOMESTIC
            ? MarketType.domesticValues() : MarketType.overseasValues();
        List<Score> latestScores = scoreReader.findLatestScoresForNormalization(marketTypes);
        if (latestScores.isEmpty()) {
            log.debug("횡단면 정규화 스킵: 대상 종목 없음, peerGroup={}", peerGroup);
            return;
        }

        Optional<List<NormalizedItemApiResponse>> normalized =
            scoreEngineProcessor.normalize(peerGroup, latestScores);
        if (normalized.isEmpty()) {
            log.info("횡단면 정규화 스킵: 표본 부족, peerGroup={}, 대상종목수={}",
                peerGroup, latestScores.size());
            return;
        }

        scoreAppender.applyNormalization(marketTypes, peerGroup, normalized.get());
        log.info("횡단면 정규화 완료: peerGroup={}, 대상종목수={}", peerGroup, latestScores.size());
    }

    /**
     * "all"(또는 null)이면 시장 구분 없이 전부, "domestic"/"overseas"면 그
     * 시장만 - {@code MarketController.getRanking}의 scope 파라미터와
     * 동일한 값 집합을 쓴다(2026-07-30 추가 - 이 필터가 없으면 국내/해외
     * 스코어 분포 차이 때문에 상위 N개가 한쪽 시장으로만 쏠렸음).
     */
    @Nullable
    private List<MarketType> scopeToMarketTypes(String scope) {
        if ("domestic".equals(scope)) {
            return MarketType.domesticValues();
        }
        if ("overseas".equals(scope)) {
            return MarketType.overseasValues();
        }
        return null;
    }

    private boolean matchesQuadrant(Score score, @Nullable Quadrant quadrant) {
        return quadrant == null || score.getQuadrant() == quadrant;
    }

    private boolean matchesScope(MarketType marketType, String scope) {
        List<MarketType> allowed = scopeToMarketTypes(scope);
        return allowed == null || allowed.contains(marketType);
    }

    /**
     * 종목 묶음 하나를 재계산한다. 예외를 삼키지 않고 호출자에게 던진다 - Spring Batch 스코어 재구성
     * Job(batch 모듈)이 청크 실패를 retry/skip/restart 정책으로 직접 판단하기 위함이다.
     */
    public void recalculateDomesticScoresChunk(List<String> stockCodes) {
        calculateDomesticChunk(stockCodes, scoreAppender::saveAll);
    }

    /** {@link #recalculateDomesticScoresChunk}와 같은 계산을 하되 from 이후를 덮어쓴다 - 재구성 전용. */
    public void rebuildDomesticScoresChunk(List<String> stockCodes, LocalDate from) {
        calculateDomesticChunk(stockCodes, results -> scoreAppender.overwriteFrom(results, from));
    }

    private void calculateDomesticChunk(List<String> stockCodes, Consumer<List<StockScoreSeriesApiResponse>> save) {
        Map<String, List<DomesticDailyPrice>> domesticDailyPricesByStockCode = fetchDomesticOhlcvHistories(stockCodes);
        if (domesticDailyPricesByStockCode.isEmpty()) {
            log.info("스코어 재계산 스킵: OHLCV 이력이 있는 종목 없음, stockCodes={}", stockCodes);
            return;
        }
        warnIfMissingHistory(stockCodes, domesticDailyPricesByStockCode.keySet());

        save.accept(scoreEngineProcessor.calculateDomestic(domesticDailyPricesByStockCode));

        log.info("스코어 재계산 완료: 대상종목수={}", domesticDailyPricesByStockCode.size());
    }

    /**
     * OHLCV 이력이 아예 없는 종목(막 등록되어 백필이 안 끝난 경우 등)은
     * 배치 요청에서 제외한다 - 포함하면 퀀트 엔진이 빈 OHLCV로 계산을 시도하다
     * 실패해 같은 배치에 포함된 다른 모든 종목의 스코어까지 갱신되지 못한다.
     */
    private Map<String, List<DomesticDailyPrice>> fetchDomesticOhlcvHistories(List<String> stockCodes) {
        LocalDate end = LocalDate.now(clock);
        LocalDate start = end.minusDays(OHLCV_LOOKBACK_DAYS);
        return domesticDailyPriceService.getDailyPrices(stockCodes, start, end).stream()
            .collect(Collectors.groupingBy(DomesticDailyPrice::getStockCode));
    }

    /** {@link #recalculateDomesticScoresChunk} 해외 버전. */
    public void recalculateOverseasScoresChunk(List<String> stockCodes) {
        calculateOverseasChunk(stockCodes, scoreAppender::saveAll);
    }

    /** {@link #rebuildDomesticScoresChunk} 해외 버전. */
    public void rebuildOverseasScoresChunk(List<String> stockCodes, LocalDate from) {
        calculateOverseasChunk(stockCodes, results -> scoreAppender.overwriteFrom(results, from));
    }

    private void calculateOverseasChunk(List<String> stockCodes, Consumer<List<StockScoreSeriesApiResponse>> save) {
        Map<String, List<OverseasDailyPrice>> pricesByStockCode = fetchOverseasOhlcvHistories(stockCodes);
        if (pricesByStockCode.isEmpty()) {
            log.info("해외 스코어 재계산 스킵: OHLCV 이력이 있는 종목 없음, stockCodes={}", stockCodes);
            return;
        }
        warnIfMissingHistory(stockCodes, pricesByStockCode.keySet());

        save.accept(scoreEngineProcessor.calculateOverseas(pricesByStockCode));

        log.info("해외 스코어 재계산 완료: 대상종목수={}", pricesByStockCode.size());
    }

    // 정규장이 끝나지 않은 미국 당일 봉은 뺀다 - 국내와 달리 배치 시각(15:36 KST)에 그날 정규장이 아직 열리지 않았다.
    private Map<String, List<OverseasDailyPrice>> fetchOverseasOhlcvHistories(List<String> stockCodes) {
        LocalDate end = OverseasTradingDayPolicy.latestCompletedDate(clock.instant());
        LocalDate start = end.minusDays(OHLCV_LOOKBACK_DAYS);
        return dailyPriceReader
            .findOverseasByCodesBetweenDesc(stockCodes, start, end)
            .stream()
            .collect(Collectors.groupingBy(OverseasDailyPrice::getStockCode));
    }

    private void warnIfMissingHistory(List<String> requested, Set<String> withHistory) {
        List<String> skipped = requested.stream()
            .filter(code -> !withHistory.contains(code))
            .toList();
        if (!skipped.isEmpty()) {
            log.warn("스코어 재계산 제외(OHLCV 이력 없음): stockCodes={}", skipped);
        }
    }
}
