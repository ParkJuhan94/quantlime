package com.quantlime.batch.market;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.batch.common.BatchLaunchRejectedException.Reason;
import com.quantlime.price.scheduler.DomesticRegularCloseCaptureScheduler;
import com.quantlime.price.service.OverseasPreviousCloseRefreshService;
import com.quantlime.tradingflow.service.StockInvestorTradingRefreshService;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class MarketDataStartupCatchUpTest {

    private static final long EXECUTION_ID = 11L;

    @Mock
    private BatchJobLaunchService launchService;

    @Mock
    private MarketRefreshDuePolicy duePolicy;

    @Mock
    private DomesticRegularCloseCaptureScheduler domesticRegularCloseCaptureScheduler;

    @Mock
    private OverseasPreviousCloseRefreshService overseasPreviousCloseRefreshService;

    @Mock
    private StockInvestorTradingRefreshService stockInvestorTradingRefreshService;

    private final TaskExecutor executor = mock(TaskExecutor.class);

    private MarketDataStartupCatchUp catchUp;

    @BeforeEach
    void setUp() {
        // 폴링 간격 1ms - 실행 중 상태를 거쳐 끝나는 경우도 바로 검증한다
        catchUp = new MarketDataStartupCatchUp(launchService, duePolicy, domesticRegularCloseCaptureScheduler,
            overseasPreviousCloseRefreshService, stockInvestorTradingRefreshService, executor, 1L);
    }

    private static BatchExecutionView viewOf(String status) {
        return new BatchExecutionView(EXECUTION_ID, 1L, MarketRefreshJobConfig.JOB_NAME, status, status, "",
            LocalDateTime.now(), null, null, List.of());
    }

    @Test
    @DisplayName("[종가 캡처 → 해외 전일 종가 → 전종목 갱신 Job(끝날 때까지 대기) → 투자자 매매동향 순서로 실행한다]")
    void catchUp_runsStepsInOrder_andWaitsForJobBeforeInvestorTrading() {
        // given: Job이 두 번 실행 중으로 보인 뒤 끝난다
        given(duePolicy.isDue()).willReturn(true);
        given(launchService.launchMarketRefresh()).willReturn(EXECUTION_ID);
        given(launchService.getExecution(EXECUTION_ID))
            .willReturn(viewOf("STARTING"), viewOf("STARTED"), viewOf("COMPLETED"));

        // when
        catchUp.catchUp();

        // then
        InOrder order = inOrder(domesticRegularCloseCaptureScheduler, overseasPreviousCloseRefreshService,
            launchService, stockInvestorTradingRefreshService);
        order.verify(domesticRegularCloseCaptureScheduler).captureIfWithinStartupSafeWindow();
        order.verify(overseasPreviousCloseRefreshService).refreshAll();
        order.verify(launchService).launchMarketRefresh();
        order.verify(launchService, times(3)).getExecution(EXECUTION_ID);
        order.verify(stockInvestorTradingRefreshService).refreshIfMissed();
    }

    @Test
    @DisplayName("[Job이 실패로 끝나도 투자자 매매동향 캐치업은 이어서 실행한다 - 실패는 Job 이력·Slack이 맡는다]")
    void catchUp_jobFailed_stillRunsInvestorTrading() {
        given(duePolicy.isDue()).willReturn(true);
        given(launchService.launchMarketRefresh()).willReturn(EXECUTION_ID);
        given(launchService.getExecution(EXECUTION_ID)).willReturn(viewOf("FAILED"));

        catchUp.catchUp();

        verify(stockInvestorTradingRefreshService).refreshIfMissed();
    }

    @Test
    @DisplayName("[같은 Job이 이미 실행 중이라 시작이 거부되면 기다리지 않고 다음 단계로 넘어간다]")
    void catchUp_launchRejected_skipsWaiting() {
        given(duePolicy.isDue()).willReturn(true);
        given(launchService.launchMarketRefresh()).willThrow(new BatchLaunchRejectedException(Reason.RUNNING, "이미 실행 중인 배치가 있습니다"));

        catchUp.catchUp();

        verify(launchService, never()).getExecution(any(Long.class));
        verify(stockInvestorTradingRefreshService).refreshIfMissed();
    }

    @Test
    @DisplayName("[이번 몫의 갱신이 이미 끝났으면 해외 전일 종가와 전종목 갱신만 건너뛴다]")
    void catchUp_refreshNotDue_skipsRefreshOnly() {
        given(duePolicy.isDue()).willReturn(false);

        catchUp.catchUp();

        verifyNoInteractions(overseasPreviousCloseRefreshService, launchService);
        verify(domesticRegularCloseCaptureScheduler).captureIfWithinStartupSafeWindow();
        verify(stockInvestorTradingRefreshService).refreshIfMissed();
    }

    @Test
    @DisplayName("[필요 여부를 확인하지 못하면 갱신을 진행한다]")
    void catchUp_duePolicyFails_runsRefresh() {
        given(duePolicy.isDue()).willThrow(new IllegalStateException("db down"));
        given(launchService.launchMarketRefresh()).willReturn(EXECUTION_ID);
        given(launchService.getExecution(EXECUTION_ID)).willReturn(viewOf("COMPLETED"));

        catchUp.catchUp();

        verify(overseasPreviousCloseRefreshService).refreshAll();
        verify(launchService).launchMarketRefresh();
    }

    @Test
    @DisplayName("[Ready 이벤트에서는 전용 실행기에 제출만 한다 - 기동 스레드를 막지 않는다]")
    void onReady_submitsToExecutorOnly() {
        catchUp.onReady();

        verify(executor).execute(any());
        verifyNoInteractions(launchService, duePolicy, domesticRegularCloseCaptureScheduler, overseasPreviousCloseRefreshService,
            stockInvestorTradingRefreshService);
    }

    @Test
    @DisplayName("[제출된 작업이 실행되면 캐치업 전체가 돈다]")
    void onReady_submittedTaskRunsCatchUp() {
        willAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).given(executor).execute(any());
        given(duePolicy.isDue()).willReturn(true);
        given(launchService.launchMarketRefresh()).willReturn(EXECUTION_ID);
        given(launchService.getExecution(EXECUTION_ID)).willReturn(viewOf("COMPLETED"));

        catchUp.onReady();

        verify(stockInvestorTradingRefreshService).refreshIfMissed();
    }
}
