package com.quantlime.batch.flowscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.batch.BatchIntegrationTestSupport;
import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.score.exception.ScoreErrorCode;
import com.quantlime.stock.domain.ListingStatus;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.Stock;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 국내 종목만 100개씩 청크로 나눠 Job 파라미터의 구간으로 계산하는지, 실패 정책(재시도·skip·서킷)이 지켜지는지 검증한다. */
class FlowScoreJobTest extends BatchIntegrationTestSupport {

    private static final LocalDate FROM = LocalDate.of(2026, 12, 4);
    private static final LocalDate TO = LocalDate.of(2026, 12, 5);

    @Test
    @DisplayName("[국내 150종목은 2청크로 Job 파라미터의 구간을 그대로 넘겨 계산하고 해외 종목은 제외한다]")
    void completes_chunksDomesticOnly_withJobParameterRange() {
        stubListedStocks(150, 3);

        BatchExecutionView view = runToEnd(launchService.launchFlowScore(FROM, TO));

        assertThat(view.status()).isEqualTo("COMPLETED");
        verify(flowScoreService, times(2)).recalculateChunk(anyList(), eq(FROM), eq(TO));
        assertThat(view.steps()).extracting(BatchExecutionView.StepView::name).containsExactly("flowScoreStep");
    }

    @Test
    @DisplayName("[엔진 호출이 한 번 실패해도 같은 청크를 다시 시도해 COMPLETED]")
    void engineFailure_isRetriedOnce() {
        stubListedStocks(3, 0);
        int[] calls = {0};
        doAnswer(invocation -> {
            if (++calls[0] == 1) {
                throw new ExternalApiException(ScoreErrorCode.NOT_FOUND_SCORE);
            }
            return null;
        }).when(flowScoreService).recalculateChunk(anyList(), any(), any());

        BatchExecutionView view = runToEnd(launchService.launchFlowScore(FROM, TO));

        assertThat(view.status()).isEqualTo("COMPLETED");
        assertThat(calls[0]).isEqualTo(2);
    }

    @Test
    @DisplayName("[한 종목만 계속 실패하면 청크를 종목 단위로 다시 써 그 종목만 skip하고 COMPLETED]")
    void failingStock_isSkippedIndividually() {
        stubListedStocks(3, 0);
        doThrow(new IllegalStateException("bad stock")).when(flowScoreService)
            .recalculateChunk(org.mockito.ArgumentMatchers.argThat(codes -> codes.contains("D00001")), any(), any());

        BatchExecutionView view = runToEnd(launchService.launchFlowScore(FROM, TO));

        assertThat(view.status()).isEqualTo("COMPLETED");
        assertThat(view.steps().get(0).skipCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("[서킷 OPEN은 skip하지 않고 FAILED로 끝나며 restart하면 같은 청크부터 이어서 COMPLETED]")
    void circuitOpen_failsAndRestartResumes() {
        stubListedStocks(150, 0);
        CallNotPermittedException open = CallNotPermittedException.createCallNotPermittedException(
            CircuitBreaker.ofDefaults("quant-engine-score-test"));
        int[] calls = {0};
        doAnswer(invocation -> {
            if (++calls[0] == 2) {
                throw open;
            }
            return null;
        }).when(flowScoreService).recalculateChunk(anyList(), any(), any());

        BatchExecutionView failed = runToEnd(launchService.launchFlowScore(FROM, TO));
        assertThat(failed.status()).isEqualTo("FAILED");

        BatchExecutionView restarted = runToEnd(launchService.restart(failed.executionId()));

        assertThat(restarted.status()).isEqualTo("COMPLETED");
        // 첫 실행: 청크1 성공 + 청크2 실패, restart: 청크2만 다시 = 총 3회
        assertThat(calls[0]).isEqualTo(3);
    }

    @Test
    @DisplayName("[COMPLETED인데 구간에 저장된 행이 0이면 Slack으로 경고하고 종료 설명에 0행을 남긴다]")
    void completedWithZeroRows_warnsAndRecordsCount() {
        stubListedStocks(3, 0);
        given(flowScoreService.countCalculatedBetween(FROM, TO)).willReturn(0L);

        long executionId = launchService.launchFlowScore(FROM, TO);
        assertThat(runToEnd(executionId).status()).isEqualTo("COMPLETED");

        // 결과 확인은 종료 시각이 저장된 뒤 afterJob에서 돌아 잠시 기다린다
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
            assertThat(launchService.getExecution(executionId).exitDescription()).contains("저장된 수급 점수 0행"));
        verify(slackWebhookClient).sendOpsMessage(contains("[배치 경고] flowScoreJob"));
    }

    @Test
    @DisplayName("[저장된 행이 있으면 종료 설명에 행 수만 남기고 경고하지 않는다]")
    void completedWithRows_recordsCountWithoutWarning() {
        stubListedStocks(3, 0);
        given(flowScoreService.countCalculatedBetween(FROM, TO)).willReturn(6L);

        long executionId = launchService.launchFlowScore(FROM, TO);
        runToEnd(executionId);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
            assertThat(launchService.getExecution(executionId).exitDescription()).contains("저장된 수급 점수 6행"));
        verify(slackWebhookClient, never()).sendOpsMessage(anyString());
    }

    private void stubListedStocks(int domesticCount, int overseasCount) {
        List<Stock> stocks = new ArrayList<>();
        IntStream.range(0, domesticCount).forEach(i -> stocks.add(
            Stock.of("D%05d".formatted(i), "국내" + i, MarketType.KOSPI, ListingStatus.LISTED, null)));
        IntStream.range(0, overseasCount).forEach(i -> stocks.add(
            Stock.of("O%05d".formatted(i), "해외" + i, MarketType.NASDAQ, ListingStatus.LISTED, null)));
        given(stockMasterService.getAllListedStocks()).willReturn(stocks);
    }
}
