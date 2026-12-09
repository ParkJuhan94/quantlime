package com.quantlime.batch.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.batch.BatchIntegrationTestSupport;
import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.batch.market.PriceScoreJobFinishedEvent;
import com.quantlime.price.dto.RegularCloseBackfillResult;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * 가격 재확정 Job: Step 순서, 시장별 대상, restart 이어하기, skip 격리, 그룹 배제, 종료 이벤트를 실제 MySQL 메타 테이블로 검증한다.
 * 시세 서비스는 mock이라 토스는 쓰지 않는다.
 */
@RecordApplicationEvents
class PriceResettleJobTest extends BatchIntegrationTestSupport {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 20);

    @Autowired
    private ApplicationEvents events;

    // 종가 확정 Step이 도는 테스트에서 결과가 null이면 종목마다 NPE로 skip된다 - 기본은 "할 일 없음"으로 둔다
    @BeforeEach
    void stubBackfillStock() {
        given(regularCloseBackfillService.backfillStock(any(), any(), any()))
            .willReturn(RegularCloseBackfillResult.of(0, 0, 0));
    }

    @Test
    @DisplayName("[ALL: 국내 재확정 → 국내 종가 확정 → 해외 재확정 순서로 돌고, 종가 확정 건수는 종료 설명에 남는다]")
    void all_runsStepsInOrder() {
        stubCodes(12, 3);
        given(regularCloseBackfillService.backfillStock(any(), any(), any()))
            .willReturn(RegularCloseBackfillResult.of(1, 0, 0));

        BatchExecutionView view = runToEnd(launchService.launchPriceResettle(PriceResettleMarket.ALL, FROM));

        assertThat(view.status()).isEqualTo("COMPLETED");
        assertThat(view.steps()).extracting(BatchExecutionView.StepView::name)
            .containsExactly("domesticResettleStep", "resettleRegularCloseConfirmStep", "overseasResettleStep");
        verify(resettlementService, times(12)).resettleOne(eq(true), any(), eq(FROM));
        verify(resettlementService, times(3)).resettleOne(eq(false), any(), eq(FROM));
        // 종가 확정 구간은 from부터 요청일 전날까지다
        verify(regularCloseBackfillService, times(12))
            .backfillStock(any(), eq(FROM), eq(LocalDate.now().minusDays(1)));
        assertThat(view.exitDescription()).contains("확정 12 · 스킵 0 · 실패 0");
    }

    @Test
    @DisplayName("[OVERSEAS: 국내 재확정과 종가 확정 Step은 읽기 0건으로 끝나고 해외만 처리한다]")
    void overseasOnly_skipsDomesticWork() {
        stubCodes(5, 4);

        BatchExecutionView view = runToEnd(launchService.launchPriceResettle(PriceResettleMarket.OVERSEAS, FROM));

        assertThat(view.status()).isEqualTo("COMPLETED");
        assertThat(view.steps()).extracting(BatchExecutionView.StepView::readCount).containsExactly(0L, 0L, 4L);
        verify(resettlementService, times(4)).resettleOne(eq(false), any(), any());
        verify(resettlementService, times(0)).resettleOne(eq(true), any(), any());
        verify(regularCloseBackfillService, times(0)).backfillStock(any(), any(), any());
    }

    @Test
    @DisplayName("[DOMESTIC: 해외 재확정은 읽기 0건이고 국내 재확정과 종가 확정만 처리한다]")
    void domesticOnly_skipsOverseasWork() {
        stubCodes(3, 4);
        given(regularCloseBackfillService.backfillStock(any(), any(), any()))
            .willReturn(RegularCloseBackfillResult.of(0, 1, 0));

        BatchExecutionView view = runToEnd(launchService.launchPriceResettle(PriceResettleMarket.DOMESTIC, FROM));

        assertThat(view.steps()).extracting(BatchExecutionView.StepView::readCount).containsExactly(3L, 3L, 0L);
        verify(resettlementService, times(0)).resettleOne(eq(false), any(), any());
    }

    @Test
    @DisplayName("[서킷 OPEN은 skip하지 않고 FAILED가 되며, restart는 이미 끝난 청크를 다시 하지 않고 다음 종목부터 이어서 COMPLETED]")
    void circuitOpen_failsAndRestartResumes() {
        stubCodes(25, 0);
        String failingCode = "D00010";
        AtomicBoolean fail = new AtomicBoolean(true);
        CallNotPermittedException open = CallNotPermittedException.createCallNotPermittedException(
            CircuitBreaker.ofDefaults("toss-test"));
        doAnswer(invocation -> {
            if (fail.get() && failingCode.equals(invocation.getArgument(1))) {
                throw open;
            }
            return 1;
        }).when(resettlementService).resettleOne(eq(true), any(), any());

        BatchExecutionView failed = runToEnd(launchService.launchPriceResettle(PriceResettleMarket.DOMESTIC, FROM));

        assertThat(failed.status()).isEqualTo("FAILED");
        // 서킷 OPEN은 재시도·skip 없이 바로 Step을 실패시킨다
        verify(resettlementService, times(1)).resettleOne(eq(true), eq(failingCode), any());

        fail.set(false);
        BatchExecutionView restarted = runToEnd(launchService.restart(failed.executionId()));

        assertThat(restarted.status()).isEqualTo("COMPLETED");
        assertThat(restarted.jobInstanceId()).isEqualTo(failed.jobInstanceId());
        // 첫 청크(D00000~D00009)는 한 번만 처리됐고, 실패한 청크부터 이어서 처리됐다
        IntStream.range(0, 10).forEach(i -> verify(resettlementService, times(1))
            .resettleOne(eq(true), eq("D%05d".formatted(i)), any()));
        verify(resettlementService, times(2)).resettleOne(eq(true), eq(failingCode), any());
        IntStream.range(10, 25).forEach(i -> verify(resettlementService, times(1 + (i == 10 ? 1 : 0)))
            .resettleOne(eq(true), eq("D%05d".formatted(i)), any()));
    }

    @Test
    @DisplayName("[한 종목만 계속 실패하면 그 종목만 skip하고 COMPLETED - 이전엔 개수 제한 없이 삼켰다]")
    void failingStock_isSkippedIndividually() {
        stubCodes(3, 0);
        given(resettlementService.resettleOne(eq(true), eq("D00001"), any()))
            .willThrow(new IllegalStateException("bad stock"));
        given(regularCloseBackfillService.backfillStock(any(), any(), any()))
            .willReturn(RegularCloseBackfillResult.of(0, 0, 0));

        BatchExecutionView view = runToEnd(launchService.launchPriceResettle(PriceResettleMarket.DOMESTIC, FROM));

        assertThat(view.status()).isEqualTo("COMPLETED");
        BatchExecutionView.StepView domestic = view.steps().stream()
            .filter(step -> step.name().equals("domesticResettleStep")).findFirst().orElseThrow();
        assertThat(domestic.skipCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("[skip 상한(50)을 넘게 실패하면 FAILED가 된다 - 시세 서버가 통째로 죽은 경우 '0건 완료'로 끝나지 않는다]")
    void tooManyFailures_failsTheJob() {
        stubCodes(70, 0);
        given(resettlementService.resettleOne(anyBoolean(), any(), any()))
            .willThrow(new IllegalStateException("toss down"));

        BatchExecutionView view = runToEnd(launchService.launchPriceResettle(PriceResettleMarket.DOMESTIC, FROM));

        assertThat(view.status()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("[실행 중에는 같은 그룹의 갱신·재구성·종가 확정·재확정 시작을 모두 거부한다]")
    void whileRunning_groupJobsAreRejected() throws Exception {
        stubCodes(1, 0);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            release.await(30, TimeUnit.SECONDS);
            return 1;
        }).when(resettlementService).resettleOne(eq(true), any(), any());

        long executionId = launchService.launchPriceResettle(PriceResettleMarket.DOMESTIC, FROM);
        try {
            assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> launchService.launchMarketRefresh())
                .isInstanceOf(BatchLaunchRejectedException.class);
            assertThatThrownBy(() -> launchService.launchScoreRebuild(FROM))
                .isInstanceOf(BatchLaunchRejectedException.class);
            assertThatThrownBy(() -> launchService.launchRegularCloseBackfill(List.of(), 5))
                .isInstanceOf(BatchLaunchRejectedException.class);
            assertThatThrownBy(() -> launchService.launchPriceResettle(PriceResettleMarket.ALL, FROM))
                .isInstanceOf(BatchLaunchRejectedException.class);
        } finally {
            release.countDown();
        }
        assertThat(runToEnd(executionId).status()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("[끝나면 상태와 무관하게 그룹 Job 종료 이벤트를 발행한다 - 건너뛴 15:36 갱신을 이어 돌리는 근거]")
    void finished_publishesEvent() {
        stubCodes(1, 0);
        given(regularCloseBackfillService.backfillStock(any(), any(), any()))
            .willReturn(RegularCloseBackfillResult.of(0, 0, 0));

        BatchExecutionView view = runToEnd(launchService.launchPriceResettle(PriceResettleMarket.DOMESTIC, FROM));

        assertThat(events.stream(PriceScoreJobFinishedEvent.class))
            .anySatisfy(event -> {
                assertThat(event.jobName()).isEqualTo(PriceResettleJobConfig.JOB_NAME);
                assertThat(event.executionId()).isEqualTo(view.executionId());
                assertThat(event.status().name()).isEqualTo("COMPLETED");
            });
    }

    private void stubCodes(int domesticCount, int overseasCount) {
        given(resettlementService.listedStockCodes(true)).willReturn(
            IntStream.range(0, domesticCount).mapToObj("D%05d"::formatted).toList());
        given(resettlementService.listedStockCodes(false)).willReturn(
            IntStream.range(0, overseasCount).mapToObj("O%05d"::formatted).toList());
    }
}
