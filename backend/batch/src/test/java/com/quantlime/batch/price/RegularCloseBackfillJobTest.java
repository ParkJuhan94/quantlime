package com.quantlime.batch.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.batch.BatchIntegrationTestSupport;
import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.market.PriceScoreJobFinishedEvent;
import com.quantlime.price.dto.RegularCloseBackfillResult;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/** 정규장 종가 소급 확정 Job: 구간 고정, 종목 지정, 건수 집계, restart 이어하기, 종료 이벤트를 실제 MySQL 메타 테이블로 검증한다. */
@RecordApplicationEvents
class RegularCloseBackfillJobTest extends BatchIntegrationTestSupport {

    @Autowired
    private ApplicationEvents events;

    @Test
    @DisplayName("[구간은 시작 시각 기준 windowStart~windowEnd로 고정돼 종목마다 같은 값으로 전달되고, 건수는 종료 설명에 남는다]")
    void completes_withFixedWindowAndCounts() {
        stubTargets(25);
        given(regularCloseBackfillService.backfillStock(any(), any(), any()))
            .willReturn(RegularCloseBackfillResult.of(2, 1, 1));
        LocalDate today = LocalDate.now();

        BatchExecutionView view = runToEnd(launchService.launchRegularCloseBackfill(List.of(), 5));

        assertThat(view.status()).isEqualTo("COMPLETED");
        assertThat(view.steps()).extracting(BatchExecutionView.StepView::name)
            .containsExactly("regularCloseConfirmStep");
        verify(regularCloseBackfillService, times(25))
            .backfillStock(any(), eq(today.minusDays(5)), eq(today.minusDays(1)));
        assertThat(view.exitDescription()).contains("확정 50 · 스킵 25 · 실패 25");
        // 종목 코드를 넘기지 않았으니 전종목 규칙(빈 목록)으로 대상을 정한다
        verify(regularCloseBackfillService).resolveTargets(List.of());
    }

    @Test
    @DisplayName("[종목 코드를 넘기면 그 코드로 대상을 정한다]")
    void stockCodes_areForwardedToTargetResolution() {
        given(regularCloseBackfillService.resolveTargets(List.of("005930", "000660")))
            .willReturn(List.of("005930", "000660"));
        given(regularCloseBackfillService.backfillStock(any(), any(), any()))
            .willReturn(RegularCloseBackfillResult.of(1, 0, 0));

        BatchExecutionView view = runToEnd(launchService.launchRegularCloseBackfill(List.of("005930", "000660"), 3));

        assertThat(view.status()).isEqualTo("COMPLETED");
        verify(regularCloseBackfillService).backfillStock(eq("005930"), any(), any());
        verify(regularCloseBackfillService).backfillStock(eq("000660"), any(), any());
        assertThat(view.exitDescription()).contains("확정 2 · 스킵 0 · 실패 0");
    }

    @Test
    @DisplayName("[서킷 OPEN으로 중간 청크가 실패하면 FAILED, restart는 같은 구간으로 끊긴 청크부터 이어서 COMPLETED]")
    void restart_resumesFromFailedChunk_withSameWindow() {
        stubTargets(25);
        String failingCode = "D00010";
        AtomicBoolean fail = new AtomicBoolean(true);
        CallNotPermittedException open = CallNotPermittedException.createCallNotPermittedException(
            CircuitBreaker.ofDefaults("toss-test"));
        doAnswer(invocation -> {
            if (fail.get() && failingCode.equals(invocation.getArgument(0))) {
                throw open;
            }
            return RegularCloseBackfillResult.of(1, 0, 0);
        }).when(regularCloseBackfillService).backfillStock(any(), any(), any());
        LocalDate today = LocalDate.now();

        BatchExecutionView failed = runToEnd(launchService.launchRegularCloseBackfill(List.of(), 5));
        assertThat(failed.status()).isEqualTo("FAILED");

        fail.set(false);
        BatchExecutionView restarted = runToEnd(launchService.restart(failed.executionId()));

        assertThat(restarted.status()).isEqualTo("COMPLETED");
        assertThat(restarted.jobInstanceId()).isEqualTo(failed.jobInstanceId());
        // 첫 청크는 한 번만 처리됐고 구간은 처음 값 그대로다(restart가 구간을 다시 계산하지 않는다)
        IntStream.range(0, 10).forEach(i -> verify(regularCloseBackfillService, times(1))
            .backfillStock(eq("D%05d".formatted(i)), eq(today.minusDays(5)), eq(today.minusDays(1))));
        verify(regularCloseBackfillService, times(2)).backfillStock(eq(failingCode), any(), any());
    }

    @Test
    @DisplayName("[끝나면 그룹 Job 종료 이벤트를 발행한다]")
    void finished_publishesEvent() {
        stubTargets(1);
        given(regularCloseBackfillService.backfillStock(any(), any(), any()))
            .willReturn(RegularCloseBackfillResult.of(0, 0, 0));

        BatchExecutionView view = runToEnd(launchService.launchRegularCloseBackfill(List.of(), 1));

        assertThat(events.stream(PriceScoreJobFinishedEvent.class))
            .anySatisfy(event -> {
                assertThat(event.jobName()).isEqualTo(RegularCloseBackfillJobConfig.JOB_NAME);
                assertThat(event.executionId()).isEqualTo(view.executionId());
            });
    }

    private void stubTargets(int count) {
        given(regularCloseBackfillService.resolveTargets(any())).willReturn(
            IntStream.range(0, count).mapToObj("D%05d"::formatted).toList());
    }
}
