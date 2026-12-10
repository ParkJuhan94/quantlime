package com.quantlime.batch.flowscore;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.batch.common.BatchLaunchRejectedException.Reason;
import com.quantlime.flowscore.service.FlowScoreService;
import com.quantlime.tradingflow.event.StockInvestorTradingRefreshedEvent;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class FlowScoreJobTriggerTest {

    private static final LocalDate TRADE_DATE = LocalDate.of(2026, 12, 5);

    @Mock
    private BatchJobLaunchService launchService;

    @Mock
    private FlowScoreService flowScoreService;

    @InjectMocks
    private FlowScoreJobTrigger trigger;

    @Test
    @DisplayName("[마지막 계산일 다음 날부터 이벤트 거래일까지 따라잡는다 - 꺼져 있던 동안 놓친 날 포함]")
    void catchesUpFromDayAfterLatestCalculated() {
        given(flowScoreService.findLatestCalculatedTradeDate()).willReturn(Optional.of(LocalDate.of(2026, 12, 2)));

        trigger.onInvestorTradingRefreshed(new StockInvestorTradingRefreshedEvent(TRADE_DATE));

        verify(launchService).launchFlowScore(LocalDate.of(2026, 12, 3), TRADE_DATE);
    }

    @Test
    @DisplayName("[이미 그날까지 계산돼 있으면(같은 날 재실행) 그날 하루만 다시 계산한다]")
    void rerunSameDay_recomputesThatDayOnly() {
        given(flowScoreService.findLatestCalculatedTradeDate()).willReturn(Optional.of(TRADE_DATE));

        trigger.onInvestorTradingRefreshed(new StockInvestorTradingRefreshedEvent(TRADE_DATE));

        verify(launchService).launchFlowScore(TRADE_DATE, TRADE_DATE);
    }

    @Test
    @DisplayName("[계산된 값이 전혀 없으면(첫 배포) 하루치만 계산한다]")
    void noHistory_computesOneDay() {
        given(flowScoreService.findLatestCalculatedTradeDate()).willReturn(Optional.empty());

        trigger.onInvestorTradingRefreshed(new StockInvestorTradingRefreshedEvent(TRADE_DATE));

        verify(launchService).launchFlowScore(TRADE_DATE, TRADE_DATE);
    }

    @Test
    @DisplayName("[이미 실행 중이라 시작이 거부돼도, 그 밖의 오류여도 예외를 밖으로 내보내지 않는다]")
    void launchFailures_areSwallowed() {
        given(flowScoreService.findLatestCalculatedTradeDate()).willReturn(Optional.empty());
        given(launchService.launchFlowScore(any(), any()))
            .willThrow(new BatchLaunchRejectedException(Reason.RUNNING, "이미 실행 중"))
            .willThrow(new IllegalStateException("db down"));

        trigger.onInvestorTradingRefreshed(new StockInvestorTradingRefreshedEvent(TRADE_DATE));
        trigger.onInvestorTradingRefreshed(new StockInvestorTradingRefreshedEvent(TRADE_DATE));

        verify(launchService, org.mockito.Mockito.times(2)).launchFlowScore(any(), any());
        verify(launchService, never()).restart(org.mockito.ArgumentMatchers.anyLong());
    }
}
