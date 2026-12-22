package com.quantlime.score.dto.mapper;

import static lombok.AccessLevel.PRIVATE;

import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.DailyScoreSeriesApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.DivergenceApiResponse;
import com.quantlime.score.domain.Divergence;
import com.quantlime.score.domain.Grade;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.domain.Score;
import com.quantlime.score.dto.response.ScoreHistoryResponse;
import com.quantlime.score.dto.response.ScoreHistoryResponse.ScorePointResponse;
import com.quantlime.score.dto.response.ScoreMapResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.PointResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.QuadrantStocksResponse;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import com.quantlime.score.dto.response.ScoreResponse;
import com.quantlime.score.dto.response.WatchlistStateResponse;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

@NoArgsConstructor(access = PRIVATE)
public final class ScoreMapper {

    public static Score toScore(
        String stockCode, LocalDate scoreDate, DailyScoreSeriesApiResponse apiResponse) {
        return Score.of(
            stockCode,
            scoreDate,
            apiResponse.trendScore(),
            apiResponse.meanReversionScore(),
            apiResponse.compositeScore(),
            extractGrade(apiResponse),
            extractQuadrant(apiResponse),
            extractDivergence(apiResponse),
            apiResponse.insufficientData()
        );
    }

    public static void updateScoreFrom(Score score, DailyScoreSeriesApiResponse apiResponse) {
        score.updateFrom(
            apiResponse.trendScore(),
            apiResponse.meanReversionScore(),
            apiResponse.compositeScore(),
            extractGrade(apiResponse),
            extractQuadrant(apiResponse),
            extractDivergence(apiResponse),
            apiResponse.insufficientData()
        );
    }

    public static ScoreResponse toScoreResponse(Score score, @Nullable Integer shortHistoryDays) {
        return new ScoreResponse(
            score.getStockCode(),
            score.getScoreDate(),
            score.getTrendScore(),
            score.getMeanReversionScore(),
            score.getCompositeScore(),
            score.getTrendPercentile(),
            score.getMeanReversionPercentile(),
            score.getCompositePercentile(),
            gradeLabel(score.getGrade()),
            quadrantLabel(score.getQuadrant()),
            divergenceFlag(score.getDivergence()),
            divergenceMessage(score.getDivergence()),
            score.isInsufficientData(),
            shortHistoryDays
        );
    }

    public static ScoreHistoryResponse toScoreHistoryResponse(String stockCode, List<Score> scores) {
        return new ScoreHistoryResponse(stockCode, scores.stream()
            .map(score -> new ScorePointResponse(
                score.getScoreDate(),
                score.getTrendScore(),
                score.getMeanReversionScore(),
                quadrantLabel(score.getQuadrant())))
            .toList());
    }

    public static ScoreRankingResponse toScoreRankingResponse(
        Score score, String stockName, String sector, @Nullable String logoUrl, boolean overseas,
        @Nullable Double avgTradingValue, @Nullable Integer shortHistoryDays) {
        return toScoreRankingResponse(
            score, stockName, sector, logoUrl, overseas, avgTradingValue, null, shortHistoryDays);
    }

    public static ScoreRankingResponse toScoreRankingResponse(
        Score score, String stockName, String sector, @Nullable String logoUrl, boolean overseas,
        @Nullable Double avgTradingValue, @Nullable Double scoreChange,
        @Nullable Integer shortHistoryDays) {
        return new ScoreRankingResponse(
            score.getStockCode(),
            stockName,
            sector,
            score.getScoreDate(),
            score.getTrendScore(),
            score.getMeanReversionScore(),
            score.getCompositeScore(),
            score.getTrendPercentile(),
            score.getMeanReversionPercentile(),
            score.getCompositePercentile(),
            gradeLabel(score.getGrade()),
            quadrantLabel(score.getQuadrant()),
            score.isInsufficientData(),
            logoUrl,
            overseas,
            avgTradingValue,
            scoreChange,
            shortHistoryDays
        );
    }

    public static WatchlistStateResponse toWatchlistStateResponse(
        String stockCode, String stockName, @Nullable Score latest, @Nullable Score previous) {
        return new WatchlistStateResponse(
            stockCode,
            stockName,
            latest != null ? latest.getTrendScore() : null,
            latest != null ? latest.getMeanReversionScore() : null,
            latest != null ? quadrantLabel(latest.getQuadrant()) : null,
            previous != null ? quadrantLabel(previous.getQuadrant()) : null
        );
    }

    /** {@code scores}는 사분면과 두 점수가 모두 있는 행만 받는다. {@code changes}가 null이면 비교하지 않은 것이다. */
    public static ScoreMapResponse toScoreMapResponse(
        @Nullable LocalDate scoreDate, @Nullable LocalDate previousScoreDate, List<Score> scores,
        Map<String, String> nameByCode, @Nullable Map<Quadrant, Integer> changes) {
        return new ScoreMapResponse(scoreDate, previousScoreDate, Arrays.stream(Quadrant.values())
            .map(quadrant -> {
                List<PointResponse> points = scores.stream()
                    .filter(score -> score.getQuadrant() == quadrant)
                    .map(score -> new PointResponse(
                        score.getStockCode(),
                        nameByCode.getOrDefault(score.getStockCode(), score.getStockCode()),
                        roundToTenth(score.getTrendScore()),
                        roundToTenth(score.getMeanReversionScore())))
                    .toList();
                return new QuadrantStocksResponse(quadrant.getLabel(), points.size(),
                    changes != null ? changes.getOrDefault(quadrant, 0) : null, points);
            })
            .toList());
    }

    private static double roundToTenth(double value) {
        return Math.round(value * 10) / 10.0;
    }

    @Nullable
    private static Grade extractGrade(DailyScoreSeriesApiResponse apiResponse) {
        return apiResponse.grade() != null ? Grade.of(apiResponse.grade()) : null;
    }

    @Nullable
    private static Quadrant extractQuadrant(DailyScoreSeriesApiResponse apiResponse) {
        return apiResponse.quadrant() != null ? Quadrant.of(apiResponse.quadrant()) : null;
    }

    @Nullable
    private static Divergence extractDivergence(DailyScoreSeriesApiResponse apiResponse) {
        DivergenceApiResponse divergence = apiResponse.divergence();
        return divergence != null ? Divergence.of(divergence.flag(), divergence.message()) : null;
    }

    @Nullable
    private static String gradeLabel(@Nullable Grade grade) {
        return grade != null ? grade.getLabel() : null;
    }

    @Nullable
    private static String quadrantLabel(@Nullable Quadrant quadrant) {
        return quadrant != null ? quadrant.getLabel() : null;
    }

    @Nullable
    private static Boolean divergenceFlag(@Nullable Divergence divergence) {
        return divergence != null ? divergence.getFlag() : null;
    }

    @Nullable
    private static String divergenceMessage(@Nullable Divergence divergence) {
        return divergence != null ? divergence.getMessage() : null;
    }
}
