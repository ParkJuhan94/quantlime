package com.quantlime.flowscore.implement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.flowscore.domain.StockFlowScore;
import com.quantlime.flowscore.repository.StockFlowScoreRepository;
import com.quantlime.infra.python.dto.FlowScoreSeriesBatchApiResponse.DailyFlowScoreApiResponse;
import com.quantlime.infra.python.dto.FlowScoreSeriesBatchApiResponse.StockFlowScoreSeriesApiResponse;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class StockFlowScoreAppenderTest {

    private static final String CODE = "005930";
    private static final LocalDate FROM = LocalDate.of(2026, 12, 4);
    private static final LocalDate TO = LocalDate.of(2026, 12, 5);

    @Mock
    private StockFlowScoreRepository repository;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private StockFlowScoreAppender appender;

    private static DailyFlowScoreApiResponse day(String date, Double smartMoney) {
        return new DailyFlowScoreApiResponse(date, smartMoney, smartMoney, null, null, null);
    }

    private static List<StockFlowScoreSeriesApiResponse> series(DailyFlowScoreApiResponse... days) {
        return List.of(new StockFlowScoreSeriesApiResponse(CODE, List.of(days)));
    }

    @Test
    @DisplayName("[워밍업 구간(from 이전)과 to 이후 날짜는 저장하지 않고 범위 안 신규 날짜만 저장한다]")
    void saveAll_savesOnlyRequestedRange() {
        given(repository.findByStockCodeAndTradeDateBetween(CODE, FROM, TO)).willReturn(List.of());

        appender.saveAll(series(day("2026-12-03", 40.0), day("2026-12-04", 61.5), day("2026-12-05", 62.0),
            day("2026-12-06", 70.0)), FROM, TO);

        ArgumentCaptor<StockFlowScore> captor = ArgumentCaptor.forClass(StockFlowScore.class);
        verify(repository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(StockFlowScore::getTradeDate)
            .containsExactly(FROM, TO);
    }

    @Test
    @DisplayName("[후보 5개가 전부 null인 신규 날짜(워밍업 미달)는 저장하지 않는다]")
    void saveAll_skipsAllNullNewRow() {
        given(repository.findByStockCodeAndTradeDateBetween(CODE, FROM, TO)).willReturn(List.of());

        appender.saveAll(series(new DailyFlowScoreApiResponse("2026-12-05", null, null, null, null, null)), FROM, TO);

        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("[이미 있는 날짜는 새로 만들지 않고 덮어쓴다 - 값이 사라진 날도 낡은 점수를 남기지 않는다]")
    void saveAll_overwritesExistingRow() {
        StockFlowScore existing = StockFlowScore.of(CODE, TO, 50.0, 50.0, 50.0, 50.0, 50.0);
        given(repository.findByStockCodeAndTradeDateBetween(CODE, FROM, TO)).willReturn(List.of(existing));

        appender.saveAll(series(new DailyFlowScoreApiResponse("2026-12-05", 80.0, null, null, null, null)), FROM, TO);

        assertThat(existing.getSmartMoney()).isEqualTo(80.0);
        assertThat(existing.getForeignInvestor()).isNull();
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("[한 종목 저장이 실패해도 다음 종목은 계속 저장하고 종목마다 flush·clear한다]")
    void saveAll_isolatesPerStockFailure() {
        given(repository.findByStockCodeAndTradeDateBetween(eq("BAD"), any(), any()))
            .willThrow(new IllegalStateException("db"));
        given(repository.findByStockCodeAndTradeDateBetween(eq(CODE), any(), any())).willReturn(List.of());

        appender.saveAll(List.of(
            new StockFlowScoreSeriesApiResponse("BAD", List.of(day("2026-12-05", 1.0))),
            new StockFlowScoreSeriesApiResponse(CODE, List.of(day("2026-12-05", 2.0)))), FROM, TO);

        verify(repository).save(any(StockFlowScore.class));
        verify(entityManager, org.mockito.Mockito.times(2)).clear();
    }
}
