package com.quantlime.score.repository;

import com.quantlime.price.domain.QStockLiquidity;
import com.quantlime.score.domain.PeerGroup;
import com.quantlime.score.domain.QScore;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.domain.Score;
import com.quantlime.stock.domain.ListingStatus;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.QStock;
import com.querydsl.core.Tuple;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ScoreQueryRepositoryImpl implements ScoreQueryRepository {

    // 연휴가 겹쳐도 직전 거래일이 들어오는 기간. 넓히면 훑는 행이 늘고, 좁혀서 빠진 종목은 다시 찾으므로 결과는 같다.
    private static final int RECENT_SCORE_WINDOW_DAYS = 14;

    private final JPAQueryFactory queryFactory;

    @Override
    public List<Score> findLatestScoresByStockCodesOrderByCompositeScoreDesc(
        List<String> stockCodes) {
        QScore score = QScore.score;
        QScore latest = new QScore("latest");

        if (stockCodes.isEmpty()) {
            return List.of();
        }

        return queryFactory
            .selectFrom(score)
            .where(
                score.stockCode.in(stockCodes),
                latestScoreDateTuple(latest, stockCodes)
            )
            .orderBy(score.compositeScore.desc().nullsLast())
            .fetch();
    }

    @Override
    public List<Score> findTopScoresOrderByCompositeScoreDesc(
        int offset, int limit, @Nullable List<MarketType> marketTypes, @Nullable Quadrant quadrant) {
        QScore score = QScore.score;

        BooleanExpression onLatestBatch = eligibleOnLatestBatch(marketTypes);
        if (onLatestBatch == null) {
            return List.of();
        }

        return queryFactory
            .selectFrom(score)
            .where(
                onLatestBatch,
                quadrant == null ? null : score.quadrant.eq(quadrant))
            // 백분위가 같은 종목의 순서가 조회마다 달라지면 묶음 사이에 중복·누락이 생긴다.
            .orderBy(score.compositePercentile.desc().nullsLast(), score.stockCode.asc())
            .offset(offset)
            .limit(limit)
            .fetch();
    }

    @Override
    public List<Score> findLatestScoresForNormalization(@Nullable List<MarketType> marketTypes) {
        QScore score = QScore.score;

        BooleanExpression onLatestBatch = eligibleOnLatestBatch(marketTypes);
        if (onLatestBatch == null) {
            return List.of();
        }

        return queryFactory
            .selectFrom(score)
            .where(onLatestBatch)
            .fetch();
    }

    /**
     * 상장·가격지원·유동성 조건을 모두 만족하는 종목코드만 - 랭킹 조회와
     * 횡단면 정규화 모집단이 같은 기준을 공유한다(둘 다 잡주를 걸러내야
     * 하므로, 2026-09 감사 세션). v3.0부터 항상 stock을 조인한다(이전엔
     * scope=all일 때 marketTypes가 null/빈 리스트라 조인 자체가 없어
     * DELISTED/price_unsupported 종목의 스코어도 그대로 섞일 수 있었다 -
     * 방어 누락 발견). 유동성 필터(stock_liquidity.liquid)도 scope 무관하게
     * 항상 적용한다 - 잡주를 걸러내는 게 이번 감사의 핵심 목적이라 scope로
     * 우회할 수 있으면 안 된다.
     */
    private List<String> eligibleStockCodes(@Nullable List<MarketType> marketTypes) {
        QStock stock = QStock.stock;
        BooleanExpression stockFilter = stock.listingStatus.eq(ListingStatus.LISTED)
            .and(stock.priceUnsupported.isFalse());
        if (marketTypes != null && !marketTypes.isEmpty()) {
            stockFilter = stockFilter.and(stock.marketType.in(marketTypes));
        }

        return queryFactory
            .select(stock.stockCode)
            .from(stock)
            .innerJoin(QStockLiquidity.stockLiquidity)
            .on(QStockLiquidity.stockLiquidity.stockCode.eq(stock.stockCode))
            .where(stockFilter, QStockLiquidity.stockLiquidity.liquid.isTrue())
            .fetch();
    }

    /**
     * "종목별 최신 score_date" 필터를 상관 서브쿼리(행마다 재실행)가 아니라
     * 비상관 튜플 IN 서브쿼리로 표현한다 - 2026-08-19 실측: 상관 서브쿼리는
     * 205만 행 전체를 훑으며 행마다 서브쿼리를 재실행해 116.7초, 이 튜플 IN
     * 형태는 서브쿼리를 한 번만 실행(해시 인덱스로 materialize)해 약 1.3초로
     * 단축된다(약 90배). JPQL은 FROM 절에 서브쿼리(파생 테이블)를 허용하지
     * 않아 raw SQL로 검증한 파생 테이블 조인(0.82초)만큼은 못 줄이지만,
     * 기존 QueryDSL 컨벤션을 벗어나지 않고 얻을 수 있는 최선이다.
     *
     * <p>{@link #findLatestScoresByStockCodesOrderByCompositeScoreDesc}(관심종목
     * 경로, 종목 수가 작음)에서만 쓴다. 전체 랭킹/정규화 경로는 {@link
     * #eligibleOnLatestBatch}로 대체했다(2026-09 성능 감사) - 배치가 같은
     * 시장의 종목을 같은 날짜로 갱신하므로 종목별로 따로 구할 이유가 없었고, 이
     * 튜플 IN도 요청마다 9,156개 종목-날짜 그룹을 다시 materialize하는
     * 비용이 있었다.
     */
    private BooleanExpression latestScoreDateTuple(QScore latest, List<String> stockCodes) {
        return latestScoreDateTuple(latest, stockCodes, null, null);
    }

    private BooleanExpression latestScoreDateTuple(QScore latest, List<String> stockCodes,
                                                   @Nullable LocalDate from, @Nullable LocalDate onOrBefore) {
        JPAQuery<Tuple> latestDates = queryFactory
            .select(latest.stockCode, latest.scoreDate.max())
            .from(latest)
            .groupBy(latest.stockCode);
        if (stockCodes != null) {
            latestDates.where(latest.stockCode.in(stockCodes));
        }
        if (from != null) {
            latestDates.where(latest.scoreDate.goe(from));
        }
        if (onOrBefore != null) {
            latestDates.where(latest.scoreDate.loe(onOrBefore));
        }
        return Expressions.list(QScore.score.stockCode, QScore.score.scoreDate).in(latestDates);
    }

    /**
     * 기준일 직전 {@value #RECENT_SCORE_WINDOW_DAYS}일에서 먼저 찾고, 거기에 없는 종목(거래정지 등)만 기간 제한 없이
     * 다시 찾는다. 처음부터 제한 없이 찾으면 종목마다 과거 행을 전부 모으고 바깥 조회도 테이블 전체를 훑는다
     * (2026-12-23 운영 해외 3,887종목: 안쪽 집계 5.2초, 바깥 전체 스캔 186만 행).
     */
    @Override
    public List<Score> findLatestScoresOnOrBefore(List<String> stockCodes, LocalDate date) {
        if (stockCodes.isEmpty()) {
            return List.of();
        }
        List<Score> recent = fetchLatestScores(stockCodes, date.minusDays(RECENT_SCORE_WINDOW_DAYS), date);
        Set<String> found = recent.stream().map(Score::getStockCode).collect(Collectors.toSet());
        List<String> missing = stockCodes.stream().filter(stockCode -> !found.contains(stockCode)).toList();
        if (missing.isEmpty()) {
            return recent;
        }
        List<Score> result = new ArrayList<>(recent);
        result.addAll(fetchLatestScores(missing, null, date));
        return result;
    }

    private List<Score> fetchLatestScores(List<String> stockCodes, @Nullable LocalDate from, LocalDate date) {
        QScore score = QScore.score;
        QScore latest = new QScore("latest");
        return queryFactory
            .selectFrom(score)
            .where(
                score.stockCode.in(stockCodes),
                from == null ? null : score.scoreDate.goe(from),
                score.scoreDate.loe(date),
                latestScoreDateTuple(latest, stockCodes, from, date))
            .fetch();
    }

    @Override
    public Map<String, LocalDate> findLatestScoreDateByStockCode() {
        QScore score = QScore.score;
        List<Tuple> rows = queryFactory
            .select(score.stockCode, score.scoreDate.max())
            .from(score)
            .groupBy(score.stockCode)
            .fetch();

        Map<String, LocalDate> result = new HashMap<>();
        for (Tuple row : rows) {
            result.put(row.get(0, String.class), row.get(1, LocalDate.class));
        }
        return result;
    }

    @Override
    public long countNormalizedOn(LocalDate scoreDate, PeerGroup peerGroup) {
        QScore score = QScore.score;
        Long count = queryFactory
            .select(score.count())
            .from(score)
            .where(score.scoreDate.eq(scoreDate),
                score.peerGroup.eq(peerGroup),
                score.compositePercentile.isNotNull())
            .fetchOne();
        return count == null ? 0 : count;
    }

    @Override
    public List<Score> findRankingTargetScoresOn(List<MarketType> marketTypes, LocalDate scoreDate) {
        List<String> stockCodes = eligibleStockCodes(marketTypes);
        if (stockCodes.isEmpty()) {
            return List.of();
        }
        QScore score = QScore.score;
        return queryFactory
            .selectFrom(score)
            .where(score.stockCode.in(stockCodes), score.scoreDate.eq(scoreDate))
            .fetch();
    }

    /**
     * 랭킹·정규화 대상 종목의 최신 배치 행만 남기는 조건. 최신 산출일은 국내와 해외를 따로 구한다 - 산출일은 시세
     * 거래일이라 해외는 보통 국내보다 하루 늦고, 한쪽만 쉬는 날에도 어긋난다. 날짜 하나로 묶으면 뒤처진 시장이 통째로
     * 빠진다. 대상이 없으면(스코어가 아직 없는 최초 기동 등) {@code null}.
     */
    @Nullable
    private BooleanExpression eligibleOnLatestBatch(@Nullable List<MarketType> marketTypes) {
        QScore score = QScore.score;
        BooleanExpression condition = null;
        for (List<MarketType> group : List.of(MarketType.domesticValues(), MarketType.overseasValues())) {
            List<MarketType> targets = marketTypes == null || marketTypes.isEmpty()
                ? group : group.stream().filter(marketTypes::contains).toList();
            if (targets.isEmpty()) {
                continue;
            }
            LocalDate latestDate = findLatestScoreDate(targets, null);
            List<String> stockCodes = eligibleStockCodes(targets);
            if (latestDate == null || stockCodes.isEmpty()) {
                continue;
            }
            BooleanExpression groupCondition = score.stockCode.in(stockCodes).and(score.scoreDate.eq(latestDate));
            condition = condition == null ? groupCondition : condition.or(groupCondition);
        }
        return condition;
    }

    /** MAX 집계 대신 산출일 인덱스를 최신순으로 훑어 첫 행만 읽는다(운영 실측 1.1초 → 1ms 미만). */
    @Override
    @Nullable
    public LocalDate findLatestScoreDate(List<MarketType> marketTypes, @Nullable LocalDate before) {
        QScore score = QScore.score;
        QStock stock = QStock.stock;
        return queryFactory
            .select(score.scoreDate)
            .from(score)
            .innerJoin(stock).on(stock.stockCode.eq(score.stockCode))
            .where(
                stock.marketType.in(marketTypes),
                before == null ? null : score.scoreDate.lt(before))
            .orderBy(score.scoreDate.desc())
            .fetchFirst();
    }
}
