package com.quantlime.flowscore.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.flowscore.domain.StockFlowScore;
import com.quantlime.flowscore.implement.FlowScoreEngineProcessor;
import com.quantlime.flowscore.implement.StockFlowScoreAppender;
import com.quantlime.flowscore.implement.StockFlowScoreReader;
import com.quantlime.infra.python.dto.FlowScoreBatchApiRequest.StockFlowApiRequest;
import com.quantlime.infra.python.dto.FlowScoreSeriesBatchApiResponse.StockFlowScoreSeriesApiResponse;
import com.quantlime.price.domain.DomesticDailyPrice;
import com.quantlime.price.implement.DailyPriceReader;
import com.quantlime.stock.StockFixture;
import com.quantlime.stock.service.StockMasterService;
import com.quantlime.tradingflow.implement.StockInvestorTradingReader;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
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
class FlowScoreServiceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 12, 4);
    private static final LocalDate TO = LocalDate.of(2026, 12, 5);

    @Mock
    private StockMasterService stockMasterService;

    @Mock
    private DailyPriceReader dailyPriceReader;

    @Mock
    private StockInvestorTradingReader stockInvestorTradingReader;

    @Mock
    private FlowScoreEngineProcessor flowScoreEngineProcessor;

    @Mock
    private StockFlowScoreAppender stockFlowScoreAppender;

    @Mock
    private StockFlowScoreReader stockFlowScoreReader;

    @InjectMocks
    private FlowScoreService flowScoreService;

    @Test
    @DisplayName("[from 앞쪽 워밍업 구간부터 읽어 엔진에 보내고 저장은 [from, to]로 한정한다]")
    void recalculateChunk_readsWarmupWindow_andSavesRequestedRangeOnly() {
        LocalDate readFrom = FROM.minusDays(FlowScoreService.WARMUP_CALENDAR_DAYS);
        DomesticDailyPrice price = DomesticDailyPrice.of("005930", TO, 100L, 110L, 90L, 105L, 1000L);
        given(dailyPriceReader.findDomesticBetweenForCodes(List.of("005930", "000660"), readFrom, TO))
            .willReturn(List.of(price));
        given(stockInvestorTradingReader.findBetween("005930", readFrom, TO)).willReturn(List.of());
        List<StockFlowScoreSeriesApiResponse> engineResult = List.of(
            new StockFlowScoreSeriesApiResponse("005930", List.of()));
        given(flowScoreEngineProcessor.calculate(anyList())).willReturn(engineResult);

        flowScoreService.recalculateChunk(List.of("005930", "000660"), FROM, TO);

        // 일봉이 없는 000660은 요청에서 빠진다
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<StockFlowApiRequest>> captor = ArgumentCaptor.forClass(List.class);
        verify(flowScoreEngineProcessor).calculate(captor.capture());
        assertThat(captor.getValue()).extracting(StockFlowApiRequest::stockCode).containsExactly("005930");
        verify(stockFlowScoreAppender).saveAll(engineResult, FROM, TO);
    }

    @Test
    @DisplayName("[일봉 이력이 있는 종목이 없으면 엔진을 호출하지 않는다]")
    void recalculateChunk_noPrices_skips() {
        given(dailyPriceReader.findDomesticBetweenForCodes(anyList(), any(), any())).willReturn(List.of());

        flowScoreService.recalculateChunk(List.of("005930"), FROM, TO);

        verify(flowScoreEngineProcessor, never()).calculate(anyList());
        verify(stockFlowScoreAppender, never()).saveAll(anyList(), any(), any());
    }

    @Test
    @DisplayName("[엔진 호출 실패는 삼키지 않고 호출자(Job)에게 던진다]")
    void recalculateChunk_engineFailure_propagates() {
        DomesticDailyPrice price = DomesticDailyPrice.of("005930", TO, 100L, 110L, 90L, 105L, 1000L);
        given(dailyPriceReader.findDomesticBetweenForCodes(anyList(), any(), any())).willReturn(List.of(price));
        given(stockInvestorTradingReader.findBetween(eq("005930"), any(), any())).willReturn(List.of());
        given(flowScoreEngineProcessor.calculate(anyList())).willThrow(new IllegalStateException("engine down"));

        assertThatThrownBy(() -> flowScoreService.recalculateChunk(List.of("005930"), FROM, TO))
            .isInstanceOf(IllegalStateException.class);
        verify(stockFlowScoreAppender, never()).saveAll(anyList(), any(), any());
    }

    @Test
    @DisplayName("[해외 종목은 수급 점수가 없어 빈 결과를 돌려준다]")
    void getLatest_overseas_returnsEmpty() {
        given(stockMasterService.getStockByCode("AAPL")).willReturn(StockFixture.createOverseasStock("AAPL", "Apple"));

        assertThat(flowScoreService.getLatest("AAPL")).isEmpty();
        verify(stockFlowScoreReader, never()).findLatest(any());
    }

    @Test
    @DisplayName("[국내 종목은 최신 행을 응답으로 매핑하고 없으면 빈 결과다]")
    void getLatest_domestic_mapsLatestRow() {
        given(stockMasterService.getStockByCode("005930")).willReturn(StockFixture.createStock("005930", "삼성전자"));
        given(stockFlowScoreReader.findLatest("005930")).willReturn(Optional.of(
            StockFlowScore.of("005930", TO, 61.5, 55.0, 70.0, null, null)));

        var response = flowScoreService.getLatest("005930");

        assertThat(response).isPresent();
        assertThat(response.get().tradeDate()).isEqualTo(TO);
        assertThat(response.get().smartMoney()).isEqualTo(61.5);
        assertThat(response.get().foreign()).isEqualTo(55.0);
        assertThat(response.get().pensionFund()).isNull();
    }

    @Test
    @DisplayName("[계산된 값이 아직 없으면 빈 결과다]")
    void getLatest_noRow_returnsEmpty() {
        given(stockMasterService.getStockByCode("005930")).willReturn(StockFixture.createStock("005930", "삼성전자"));
        given(stockFlowScoreReader.findLatest("005930")).willReturn(Optional.empty());

        assertThat(flowScoreService.getLatest("005930")).isEmpty();
    }
}
