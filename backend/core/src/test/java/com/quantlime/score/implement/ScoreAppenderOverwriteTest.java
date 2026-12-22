package com.quantlime.score.implement;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.DailyScoreSeriesApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.DivergenceApiResponse;
import com.quantlime.infra.python.dto.ScoreSeriesBatchApiResponse.StockScoreSeriesApiResponse;
import com.quantlime.score.domain.Divergence;
import com.quantlime.score.domain.PeerGroup;
import com.quantlime.score.domain.Score;
import com.quantlime.score.repository.ScoreRepository;
import com.quantlime.support.DataJpaTestSupport;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;

/** 재구성 저장을 실제 DB로 확인한다 - 덮어쓰기·추가·낡은 행 삭제가 한 트랜잭션에서 유니크 제약과 부딪히지 않아야 한다. */
@Tag("integration")
@Import({ScoreAppender.class, ScoreAppenderOverwriteTest.ClockTestConfig.class})
class ScoreAppenderOverwriteTest extends DataJpaTestSupport {

    private static final String CODE = "005930";
    // 재확정 윈도우(최근 20일)보다 훨씬 오래된 날짜라 일반 저장(saveAll)이면 덮어쓰지 않는 구간이다
    private static final LocalDate FROM = LocalDate.of(2025, 3, 3);

    @TestConfiguration
    static class ClockTestConfig {
        @Bean
        Clock clock() {
            return Clock.systemDefaultZone();
        }
    }

    @Autowired
    private ScoreAppender scoreAppender;

    @Autowired
    private ScoreRepository scoreRepository;

    @Test
    @DisplayName("[from 이후는 새 값으로 덮어쓰고 없던 날짜는 추가하며, from 이전은 건드리지 않는다]")
    void overwriteFrom_replacesRange_andKeepsOlderRows() {
        saveScore(CODE, FROM.minusDays(1), 10.0);
        saveScore(CODE, FROM, 10.0);

        scoreAppender.overwriteFrom(List.of(series(CODE,
            day(FROM.minusDays(1), 80.0), day(FROM, 81.0), day(FROM.plusDays(1), 82.0))), FROM);

        assertThat(scoresOf(CODE)).containsExactly(82.0, 81.0, 10.0);
    }

    @Test
    @DisplayName("[새 결과에서 빠지거나 데이터 부족이 된 날짜의 옛 점수는 지운다]")
    void overwriteFrom_removesDatesMissingFromNewSeries() {
        saveScore(CODE, FROM, 10.0);
        saveScore(CODE, FROM.plusDays(1), 10.0);
        saveScore(CODE, FROM.plusDays(2), 10.0);

        scoreAppender.overwriteFrom(List.of(series(CODE,
            day(FROM, 81.0), insufficientDay(FROM.plusDays(1)))), FROM);

        assertThat(scoresOf(CODE)).containsExactly(81.0);
    }

    @Test
    @DisplayName("[새 결과의 첫 점수보다 앞선 날짜는 다시 만들 수 없으므로 from 이후라도 남긴다]")
    void overwriteFrom_keepsRowsBeforeFirstScoredDate() {
        saveScore(CODE, FROM, 10.0);
        saveScore(CODE, FROM.plusDays(1), 10.0);

        scoreAppender.overwriteFrom(List.of(series(CODE,
            insufficientDay(FROM.plusDays(1)), day(FROM.plusDays(2), 82.0))), FROM);

        assertThat(scoresOf(CODE)).containsExactly(82.0, 10.0, 10.0);
    }

    @Test
    @DisplayName("[계산 결과가 없는 종목과 재계산 대상이 아닌 종목(상장폐지)의 이력은 남는다]")
    void overwriteFrom_keepsStocksWithoutNewScores() {
        saveScore(CODE, FROM, 10.0);
        saveScore("DELISTED", FROM, 20.0);

        scoreAppender.overwriteFrom(List.of(series(CODE, insufficientDay(FROM))), FROM);

        assertThat(scoresOf(CODE)).containsExactly(10.0);
        assertThat(scoresOf("DELISTED")).containsExactly(20.0);
    }

    @Test
    @DisplayName("[한 종목의 저장이 실패해도 다음 종목은 덮어쓴다]")
    void overwriteFrom_isolatesPerStockFailure() {
        saveScore(CODE, FROM, 10.0);
        DailyScoreSeriesApiResponse unknownGrade = new DailyScoreSeriesApiResponse(FROM.toString(), 70.0, 50.0, 60.0,
            "UNKNOWN_GRADE", null, new DivergenceApiResponse(false, null), false);

        scoreAppender.overwriteFrom(List.of(series("000660", unknownGrade), series(CODE, day(FROM, 81.0))), FROM);

        assertThat(scoresOf(CODE)).containsExactly(81.0);
    }

    @Test
    @DisplayName("[이미 매겨진 백분위는 남긴다 - 이어지는 전종목 갱신이 최신 행을 다시 매길 때까지 랭킹이 비지 않는다]")
    void overwriteFrom_keepsPercentile() {
        saveScore(CODE, FROM, 10.0);

        scoreAppender.overwriteFrom(List.of(series(CODE, day(FROM, 81.0))), FROM);

        assertThat(scoreRepository.findByStockCodeAndScoreDate(CODE, FROM).orElseThrow().getCompositePercentile())
            .isEqualTo(55.0);
    }

    private void saveScore(String stockCode, LocalDate date, double composite) {
        Score score = Score.of(stockCode, date, composite, composite, composite, null, null,
            Divergence.of(false, null), false);
        score.applyNormalization(55.0, 55.0, 55.0, PeerGroup.DOMESTIC);
        scoreRepository.saveAndFlush(score);
    }

    private List<Double> scoresOf(String stockCode) {
        return scoreRepository.findByStockCodeOrderByScoreDateDesc(stockCode, Limit.of(10)).stream()
            .map(Score::getCompositeScore)
            .toList();
    }

    private static StockScoreSeriesApiResponse series(String stockCode, DailyScoreSeriesApiResponse... days) {
        return new StockScoreSeriesApiResponse(stockCode, List.of(days));
    }

    private static DailyScoreSeriesApiResponse day(LocalDate date, double composite) {
        return new DailyScoreSeriesApiResponse(date.toString(), composite, composite, composite, "BUY",
            "trend_up_oversold", new DivergenceApiResponse(false, null), false);
    }

    private static DailyScoreSeriesApiResponse insufficientDay(LocalDate date) {
        return new DailyScoreSeriesApiResponse(date.toString(), null, null, null, null, null,
            new DivergenceApiResponse(false, null), true);
    }
}
