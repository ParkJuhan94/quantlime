package com.quantlime.score.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.score.cache.ScoreMapCacheStore;
import com.quantlime.score.domain.Divergence;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.domain.Score;
import com.quantlime.score.dto.response.ScoreMapResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.PointResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.QuadrantStocksResponse;
import com.quantlime.score.implement.ScoreReader;
import com.quantlime.stock.domain.ListingStatus;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.service.StockMasterService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ScoreMapServiceTest {

    private static final LocalDate FRI = LocalDate.of(2026, 11, 27);
    private static final LocalDate THU = FRI.minusDays(1);
    private static final LocalDate WED = FRI.minusDays(2);
    private static final List<MarketType> DOMESTIC = MarketType.domesticValues();

    @Mock
    private ScoreReader scoreReader;

    @Mock
    private StockMasterService stockMasterService;

    @Mock
    private ScoreMapCacheStore scoreMapCacheStore;

    @InjectMocks
    private ScoreMapService scoreMapService;

    @BeforeEach
    void setUp() {
        lenient().when(scoreMapCacheStore.find(anyString())).thenReturn(Optional.empty());
        lenient().when(scoreReader.findLatestScoreDate(any(), any())).thenReturn(Optional.empty());
        lenient().when(stockMasterService.getStocksByCodesInOrder(anyList())).thenAnswer(invocation ->
            invocation.<List<String>>getArgument(0).stream()
                .map(code -> Stock.of(code, "종목" + code, MarketType.KOSPI, ListingStatus.LISTED, "업종"))
                .toList());
    }

    private static Score score(String code, LocalDate date, Double trend, Double reversion, Quadrant quadrant) {
        return Score.of(code, date, trend, reversion, 50.0, null, quadrant, Divergence.of(false, null), false);
    }

    private static List<Score> scores(LocalDate date, int from, int to, Quadrant quadrant) {
        return IntStream.range(from, to).mapToObj(i -> score("S" + i, date, 60.0, 60.0, quadrant)).toList();
    }

    /** 산출일을 최신순으로 등록한다. */
    private void givenDay(LocalDate before, LocalDate date, List<Score> scores) {
        given(scoreReader.findLatestScoreDate(DOMESTIC, before)).willReturn(Optional.of(date));
        given(scoreReader.findRankingTargetScoresOn(DOMESTIC, date)).willReturn(scores);
    }

    private static QuadrantStocksResponse quadrant(ScoreMapResponse response, Quadrant quadrant) {
        return response.quadrants().get(quadrant.ordinal());
    }

    @Test
    @DisplayName("[저장된 사분면으로 묶고 점수는 소수 첫째 자리로 줄인다 - 50.04가 50.0이 돼도 상승추세에 남는다]")
    void getScoreMap_groupsByStoredQuadrant() {
        // given
        givenDay(null, FRI, List.of(
            score("A", FRI, 50.04, 72.26, Quadrant.TREND_UP_OVERSOLD),
            score("B", FRI, 50.0, 80.0, Quadrant.TREND_DOWN_OVERSOLD),
            score("C", FRI, 0.0, null, null)));

        // when
        ScoreMapResponse response = scoreMapService.getScoreMap("domestic");

        // then
        assertThat(response.scoreDate()).isEqualTo(FRI);
        assertThat(response.quadrants()).extracting(QuadrantStocksResponse::quadrant)
            .containsExactly("상승추세 눌림목", "추세 연장·과열", "낙폭과대·위험", "하락추세 반등실패");
        assertThat(quadrant(response, Quadrant.TREND_UP_OVERSOLD).points())
            .containsExactly(new PointResponse("A", "종목A", 50.0, 72.3));
        assertThat(response.quadrants()).extracting(QuadrantStocksResponse::count).containsExactly(1, 0, 1, 0);
        verify(scoreMapCacheStore).save("domestic", response);
    }

    @Test
    @DisplayName("[변화는 두 날 모두 스코어가 있는 종목만으로 세고, 새로 들어온 종목은 증가로 치지 않는다]")
    void getScoreMap_changeCountsOnlyCommonStocks() {
        // given: 20종목 중 3종목이 과열 → 눌림목으로 옮기고, 새 종목 하나가 눌림목에 들어온다
        List<Score> today = new ArrayList<>(scores(FRI, 0, 13, Quadrant.TREND_UP_OVERSOLD));
        today.addAll(scores(FRI, 13, 20, Quadrant.TREND_UP_OVERBOUGHT));
        today.addAll(scores(FRI, 20, 21, Quadrant.TREND_UP_OVERSOLD));
        List<Score> yesterday = new ArrayList<>(scores(THU, 0, 10, Quadrant.TREND_UP_OVERSOLD));
        yesterday.addAll(scores(THU, 10, 20, Quadrant.TREND_UP_OVERBOUGHT));
        givenDay(null, FRI, today);
        givenDay(FRI, THU, yesterday);

        // when
        ScoreMapResponse response = scoreMapService.getScoreMap("domestic");

        // then
        assertThat(response.previousScoreDate()).isEqualTo(THU);
        assertThat(response.quadrants()).extracting(QuadrantStocksResponse::count).containsExactly(14, 7, 0, 0);
        assertThat(response.quadrants()).extracting(QuadrantStocksResponse::change).containsExactly(3, -3, 0, 0);
    }

    @Test
    @DisplayName("[최신 산출일에 일부 종목만 있으면(배치 진행 중) 직전 산출일 지도를 준다]")
    void getScoreMap_partialLatestDay_fallsBackToPreviousDay() {
        // given
        givenDay(null, FRI, scores(FRI, 0, 8, Quadrant.TREND_DOWN_OVERSOLD));
        givenDay(FRI, THU, scores(THU, 0, 10, Quadrant.TREND_UP_OVERSOLD));
        givenDay(THU, WED, scores(WED, 0, 10, Quadrant.TREND_UP_OVERSOLD));

        // when
        ScoreMapResponse response = scoreMapService.getScoreMap("domestic");

        // then
        assertThat(response.scoreDate()).isEqualTo(THU);
        assertThat(response.previousScoreDate()).isEqualTo(WED);
        assertThat(quadrant(response, Quadrant.TREND_UP_OVERSOLD).count()).isEqualTo(10);
    }

    @Test
    @DisplayName("[최신 산출일의 종목 수가 직전의 정확히 90%면 그대로 쓴다]")
    void getScoreMap_exactlyNinetyPercent_usesLatestDay() {
        givenDay(null, FRI, scores(FRI, 0, 9, Quadrant.TREND_UP_OVERSOLD));
        givenDay(FRI, THU, scores(THU, 0, 10, Quadrant.TREND_UP_OVERSOLD));

        ScoreMapResponse response = scoreMapService.getScoreMap("domestic");

        assertThat(response.scoreDate()).isEqualTo(FRI);
        assertThat(response.previousScoreDate()).isEqualTo(THU);
    }

    @Test
    @DisplayName("[직전 산출일에 겹치는 종목이 90% 미만이거나 5일 이상 벌어지면 비교하지 않는다]")
    void getScoreMap_notComparable_changeIsNull() {
        // given: 직전 날에 8/10만 있다
        givenDay(null, FRI, scores(FRI, 0, 10, Quadrant.TREND_UP_OVERSOLD));
        givenDay(FRI, THU, scores(THU, 0, 8, Quadrant.TREND_UP_OVERSOLD));

        // when & then
        assertNotCompared(scoreMapService.getScoreMap("domestic"));

        // given: 종목은 모두 겹치지만 5일 전이다
        LocalDate fiveDaysBefore = FRI.minusDays(5);
        givenDay(FRI, fiveDaysBefore, scores(fiveDaysBefore, 0, 10, Quadrant.TREND_UP_OVERSOLD));

        // when & then
        assertNotCompared(scoreMapService.getScoreMap("domestic"));
    }

    private static void assertNotCompared(ScoreMapResponse response) {
        assertThat(response.scoreDate()).isEqualTo(FRI);
        assertThat(response.previousScoreDate()).isNull();
        assertThat(response.quadrants()).extracting(QuadrantStocksResponse::change).containsOnlyNulls();
    }

    @Test
    @DisplayName("[스코어가 하나도 없으면 날짜는 null이고 빈 사분면 4개를 준다]")
    void getScoreMap_noScores_returnsEmptyQuadrants() {
        ScoreMapResponse response = scoreMapService.getScoreMap("overseas");

        assertThat(response.scoreDate()).isNull();
        assertThat(response.quadrants()).hasSize(4).allSatisfy(group -> assertThat(group.points()).isEmpty());
        verify(scoreReader).findLatestScoreDate(eq(MarketType.overseasValues()), any());
    }

    @Test
    @DisplayName("[캐시에 있으면 DB를 조회하지 않는다]")
    void getScoreMap_cached_skipsDatabase() {
        ScoreMapResponse cached = new ScoreMapResponse(FRI, THU, List.of());
        given(scoreMapCacheStore.find("domestic")).willReturn(Optional.of(cached));

        assertThat(scoreMapService.getScoreMap("domestic")).isSameAs(cached);
        verifyNoInteractions(scoreReader);
    }
}
