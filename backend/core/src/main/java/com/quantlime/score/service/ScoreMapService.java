package com.quantlime.score.service;

import com.quantlime.score.cache.ScoreMapCacheStore;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.domain.Score;
import com.quantlime.score.dto.mapper.ScoreMapper;
import com.quantlime.score.dto.response.ScoreMapResponse;
import com.quantlime.score.implement.ScoreReader;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.service.StockMasterService;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 홈 신호 지도 - 랭킹 대상 전 종목의 두 점수와 사분면별 종목 수, 직전 산출일 대비 변화를 만든다. */
@Service
@RequiredArgsConstructor
public class ScoreMapService {

    // 이보다 적게 겹치면 비교하지 않는다. 배치가 도는 중이거나 중간에 끊긴 날은 일부 종목만 스코어가 있어, 그대로 세면
    // 시장이 크게 움직인 것처럼 보인다.
    private static final double MIN_COVERAGE = 0.9;
    // 긴 연휴를 사이에 둔 두 날은 "전 거래일 대비"로 읽히지 않게 비교하지 않는다(금 → 화 4일까지 허용).
    private static final int MAX_COMPARISON_GAP_DAYS = 4;

    private final ScoreReader scoreReader;
    private final StockMasterService stockMasterService;
    private final ScoreMapCacheStore scoreMapCacheStore;
    // 캐시 미스가 몰릴 때 시장별로 한 번만 조회한다(ScoreService.rankingCacheLoadLocks와 같은 이유, 키는 2개뿐이다).
    private final ConcurrentHashMap<String, Object> loadLocks = new ConcurrentHashMap<>();

    /** 신호 지도를 준다. {@code scope}는 domestic 또는 overseas이고, 두 시장은 산출일이 달라 한 지도로 섞지 않는다. */
    @Transactional(readOnly = true)
    public ScoreMapResponse getScoreMap(String scope) {
        ScoreMapResponse cached = scoreMapCacheStore.find(scope).orElse(null);
        if (cached != null) {
            return cached;
        }
        synchronized (loadLocks.computeIfAbsent(scope, key -> new Object())) {
            // 락을 기다리는 동안 다른 스레드가 채웠을 수 있다.
            return scoreMapCacheStore.find(scope).orElseGet(() -> {
                ScoreMapResponse scoreMap = buildScoreMap(
                    "overseas".equals(scope) ? MarketType.overseasValues() : MarketType.domesticValues());
                scoreMapCacheStore.save(scope, scoreMap);
                return scoreMap;
            });
        }
    }

    private ScoreMapResponse buildScoreMap(List<MarketType> marketTypes) {
        DailyScores current = findDailyScores(marketTypes, null);
        if (current == null) {
            return ScoreMapper.toScoreMapResponse(null, null, List.of(), Map.of(), null);
        }
        DailyScores previous = findDailyScores(marketTypes, current.date());
        // 15:36 배치가 도는 동안에는 최신 산출일에 일부 종목만 있다 - 끝날 때까지 직전 산출일 지도를 준다.
        if (previous != null && current.scores().size() < previous.scores().size() * MIN_COVERAGE) {
            current = previous;
            previous = findDailyScores(marketTypes, current.date());
        }

        Map<Quadrant, Integer> changes = countChanges(current, previous);
        Map<String, String> nameByCode = stockMasterService
            .getStocksByCodesInOrder(current.scores().stream().map(Score::getStockCode).toList()).stream()
            .collect(Collectors.toMap(Stock::getStockCode, Stock::getDisplayName));
        return ScoreMapper.toScoreMapResponse(
            current.date(), changes != null && previous != null ? previous.date() : null,
            current.scores(), nameByCode, changes);
    }

    @Nullable
    private DailyScores findDailyScores(List<MarketType> marketTypes, @Nullable LocalDate before) {
        LocalDate date = scoreReader.findLatestScoreDate(marketTypes, before).orElse(null);
        if (date == null) {
            return null;
        }
        // 두 점수 중 하나라도 없으면 사분면이 없어 지도에 찍을 수 없다.
        return new DailyScores(date, scoreReader.findRankingTargetScoresOn(marketTypes, date).stream()
            .filter(score -> score.getQuadrant() != null
                && score.getTrendScore() != null && score.getMeanReversionScore() != null)
            .toList());
    }

    /** 두 날 모두 스코어가 있는 종목만으로 센다 - 새로 상장하거나 유동성 기준을 넘은 종목이 증가로 잡히지 않는다. */
    @Nullable
    private Map<Quadrant, Integer> countChanges(DailyScores current, @Nullable DailyScores previous) {
        if (previous == null || current.scores().isEmpty()
            || ChronoUnit.DAYS.between(previous.date(), current.date()) > MAX_COMPARISON_GAP_DAYS) {
            return null;
        }
        Map<String, Quadrant> previousByCode = previous.scores().stream()
            .collect(Collectors.toMap(Score::getStockCode, Score::getQuadrant));
        Map<Quadrant, Integer> changes = new EnumMap<>(Quadrant.class);
        int compared = 0;
        for (Score score : current.scores()) {
            Quadrant before = previousByCode.get(score.getStockCode());
            if (before != null) {
                compared++;
                changes.merge(score.getQuadrant(), 1, Integer::sum);
                changes.merge(before, -1, Integer::sum);
            }
        }
        return compared < current.scores().size() * MIN_COVERAGE ? null : changes;
    }

    private record DailyScores(LocalDate date, List<Score> scores) {
    }
}
