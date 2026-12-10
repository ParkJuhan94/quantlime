package com.quantlime.batch.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.batch.BatchIntegrationTestSupport;
import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.market.service.MarketDataRefreshService.GroupResult;
import com.quantlime.market.service.MarketDataRefreshService.RefreshResult;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 전종목 갱신 Job의 판정(타임아웃·락 점유만 FAILED, 삼킨 실패는 COMPLETED + 건수), 실패 알림, 이어서 실행, 중복 실행 거부를
 * 검증한다. {@code MarketDataRefreshService}는 mock이라 Kafka·Toss·Redis는 쓰지 않는다.
 */
@RecordApplicationEvents
class MarketRefreshJobTest extends BatchIntegrationTestSupport {

    @Autowired
    private ApplicationEvents events;

    private static RefreshResult result(boolean domesticFinished, long domesticFailed, long overseasFailed) {
        return new RefreshResult(
            new GroupResult(2598, domesticFinished ? 2598 : 1500, domesticFailed, domesticFinished),
            new GroupResult(5504, 5504, overseasFailed, true));
    }

    @Test
    @DisplayName("[전부 끝나면 COMPLETED - 삼킨 실패가 있어도 실패로 만들지 않고 종료 설명과 skip 수에 건수만 남긴다]")
    void completes_withSwallowedFailuresInExitDescription() {
        given(marketDataRefreshService.refreshAllExclusively()).willReturn(Optional.of(result(true, 3, 10)));

        BatchExecutionView view = runToEnd(launchService.launchMarketRefresh());

        assertThat(view.status()).isEqualTo("COMPLETED");
        assertThat(view.jobName()).isEqualTo(MarketRefreshJobConfig.JOB_NAME);
        assertThat(view.exitDescription()).contains("국내 2598/2598(실패 3), 해외 5504/5504(실패 10)");
        BatchExecutionView.StepView step = view.steps().get(0);
        assertThat(step.name()).isEqualTo(MarketRefreshJobConfig.STEP_NAME);
        assertThat(step.writeCount()).isEqualTo(2598 + 5504 - 13);
        assertThat(step.skipCount()).isEqualTo(13);
        verify(slackWebhookClient, never()).sendOpsMessage(argThat(message -> message.contains("marketRefreshJob")));
        // 15:36을 넘긴 갱신 뒤 지연 갱신 판정(MarketRefreshAfterPriceJobTrigger)이 돌 수 있게 종료를 알린다
        assertThat(events.stream(PriceScoreJobFinishedEvent.class))
            .anySatisfy(event -> {
                assertThat(event.jobName()).isEqualTo(MarketRefreshJobConfig.JOB_NAME);
                assertThat(event.executionId()).isEqualTo(view.executionId());
            });
    }

    @Test
    @DisplayName("[fan-in 대기 시간 초과면 FAILED와 [배치 실패] Slack, 이어서 실행하면 같은 인스턴스로 COMPLETED]")
    void fanInTimeout_failsAndNotifies_thenRestartCompletes() {
        given(marketDataRefreshService.refreshAllExclusively())
            .willReturn(Optional.of(result(false, 0, 0)))
            .willReturn(Optional.of(result(true, 0, 0)));

        BatchExecutionView failed = runToEnd(launchService.launchMarketRefresh());

        assertThat(failed.status()).isEqualTo("FAILED");
        verify(slackWebhookClient).sendOpsMessage(argThat(message ->
            message.contains("[배치 실패] marketRefreshJob") && message.contains("fan-in 대기 시간 초과")));

        BatchExecutionView restarted = runToEnd(launchService.restart(failed.executionId()));
        assertThat(restarted.status()).isEqualTo("COMPLETED");
        assertThat(restarted.jobInstanceId()).isEqualTo(failed.jobInstanceId());
    }

    @Test
    @DisplayName("[락을 다른 실행(고아 락)이 쥐고 있으면 조용히 넘어가지 않고 FAILED]")
    void lockHeld_fails() {
        given(marketDataRefreshService.refreshAllExclusively()).willReturn(Optional.empty());

        BatchExecutionView view = runToEnd(launchService.launchMarketRefresh());

        assertThat(view.status()).isEqualTo("FAILED");
        verify(slackWebhookClient).sendOpsMessage(argThat(message ->
            message.contains("marketRefreshJob") && message.contains("lock:market-data-refresh")));
    }

    @Test
    @DisplayName("[실행 중에 또 시작하면 거부한다 - 15:36 스케줄러와 기동 캐치업·수동 트리거가 겹쳐도 한 번만 돈다]")
    void secondLaunch_whileRunning_isRejected() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            release.await(30, TimeUnit.SECONDS);
            return Optional.of(result(true, 0, 0));
        }).when(marketDataRefreshService).refreshAllExclusively();

        long executionId = launchService.launchMarketRefresh();
        try {
            assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> launchService.launchMarketRefresh())
                .isInstanceOf(BatchLaunchRejectedException.class);
        } finally {
            release.countDown();
        }
        assertThat(runToEnd(executionId).status()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("[갱신 본문은 실제 트랜잭션 밖에서 돈다 - AFTER_COMMIT 발행 리스너가 커밋까지 미뤄지면 fan-in과 서로 기다린다]")
    void refreshRunsOutsideActualTransaction() {
        // MarketEventPublisher는 @TransactionalEventListener(AFTER_COMMIT, fallbackExecution = true)로 fan-out을 Kafka에
        // 보낸다. 실제 트랜잭션이 활성이면 발행이 Tasklet 커밋 뒤로 미뤄지는데, Tasklet은 그 안에서 fan-in 완료를 최대
        // 100분 기다린다 - 2026-12-08 운영 배포 직후 3,023종목이 한 건도 발행되지 않고 Job이 멈췄다.
        AtomicBoolean transactionActive = new AtomicBoolean(true);
        doAnswer(invocation -> {
            transactionActive.set(TransactionSynchronizationManager.isActualTransactionActive());
            return Optional.of(result(true, 0, 0));
        }).when(marketDataRefreshService).refreshAllExclusively();

        assertThat(runToEnd(launchService.launchMarketRefresh()).status()).isEqualTo("COMPLETED");
        assertThat(transactionActive).isFalse();
    }
}
