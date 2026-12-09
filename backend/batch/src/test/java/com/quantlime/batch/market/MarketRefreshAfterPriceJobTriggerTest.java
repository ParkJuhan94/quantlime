package com.quantlime.batch.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.batch.price.PriceResettleJobConfig;
import com.quantlime.batch.price.RegularCloseBackfillJobConfig;
import com.quantlime.batch.score.ScoreRebuildJobConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.BatchStatus;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class MarketRefreshAfterPriceJobTriggerTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    // 2026-12-08(화) 16:30 - 정기 갱신 15:36은 이미 지났다
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T07:30:00Z"), ZONE);

    @Mock
    private BatchJobLaunchService launchService;

    private MarketRefreshDeferral deferral;
    private MarketRefreshAfterPriceJobTrigger trigger;

    @BeforeEach
    void setUp() {
        deferral = new MarketRefreshDeferral(CLOCK);
        trigger = new MarketRefreshAfterPriceJobTrigger(launchService, deferral, CLOCK);
    }

    @Test
    @DisplayName("[15:36 갱신이 거부됐고 그 뒤 완료된 갱신이 없으면, 그룹 Job이 끝났을 때 갱신을 시작한다]")
    void rejected_noRefreshSince_launches() {
        deferral.markRejected();
        given(launchService.recentExecutions(anyInt())).willReturn(List.of());

        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            RegularCloseBackfillJobConfig.JOB_NAME, 5L, BatchStatus.COMPLETED));

        verify(launchService).launchMarketRefresh();
    }

    @Test
    @DisplayName("[그룹 Job이 FAILED로 끝나도 갱신은 필요하므로 시작한다]")
    void failedJob_stillLaunches() {
        deferral.markRejected();
        given(launchService.recentExecutions(anyInt())).willReturn(List.of());

        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            PriceResettleJobConfig.JOB_NAME, 5L, BatchStatus.FAILED));

        verify(launchService).launchMarketRefresh();
    }

    @Test
    @DisplayName("[거부 기록이 없으면 장중에 끝난 복구 Job 뒤에는 갱신을 시작하지 않는다]")
    void notRejected_doesNotLaunch() {
        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            PriceResettleJobConfig.JOB_NAME, 5L, BatchStatus.COMPLETED));

        verify(launchService, never()).launchMarketRefresh();
    }

    @Test
    @DisplayName("[오늘 15:36 이후 이미 완료된 갱신이 있으면 다시 시작하지 않는다 - 이전 시각 완료나 실패한 갱신은 세지 않는다]")
    void refreshAlreadyCompletedSince_doesNotLaunch() {
        deferral.markRejected();
        given(launchService.recentExecutions(anyInt())).willReturn(List.of(
            refresh("COMPLETED", LocalDateTime.of(2026, 12, 8, 15, 20)),
            refresh("FAILED", LocalDateTime.of(2026, 12, 8, 16, 0)),
            refresh("COMPLETED", LocalDateTime.of(2026, 12, 8, 16, 10))));

        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            PriceResettleJobConfig.JOB_NAME, 5L, BatchStatus.COMPLETED));

        verify(launchService, never()).launchMarketRefresh();
    }

    @Test
    @DisplayName("[15:36 이전에 끝난 갱신이나 실패한 갱신만 있으면 시작한다]")
    void onlyEarlierOrFailedRefreshes_launches() {
        deferral.markRejected();
        given(launchService.recentExecutions(anyInt())).willReturn(List.of(
            refresh("COMPLETED", LocalDateTime.of(2026, 12, 8, 15, 20)),
            refresh("FAILED", LocalDateTime.of(2026, 12, 8, 16, 0))));

        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            PriceResettleJobConfig.JOB_NAME, 5L, BatchStatus.COMPLETED));

        verify(launchService).launchMarketRefresh();
    }

    @Test
    @DisplayName("[스코어 재구성이 COMPLETED면 MarketRefreshAfterRebuildTrigger가 시작하므로 여기서는 시작하지 않는다]")
    void rebuildCompleted_isLeftToRebuildTrigger() {
        deferral.markRejected();

        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            ScoreRebuildJobConfig.JOB_NAME, 5L, BatchStatus.COMPLETED));

        verify(launchService, never()).launchMarketRefresh();
    }

    @Test
    @DisplayName("[스코어 재구성이 FAILED로 끝나면 이쪽에서 시작한다]")
    void rebuildFailed_launches() {
        deferral.markRejected();
        given(launchService.recentExecutions(anyInt())).willReturn(List.of());

        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            ScoreRebuildJobConfig.JOB_NAME, 5L, BatchStatus.FAILED));

        verify(launchService).launchMarketRefresh();
    }

    @Test
    @DisplayName("[시작하면 거부 기록을 지워 다음 그룹 Job 종료에서 또 시작하지 않는다]")
    void launched_clearsDeferral() {
        deferral.markRejected();
        given(launchService.recentExecutions(anyInt())).willReturn(List.of());

        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            PriceResettleJobConfig.JOB_NAME, 5L, BatchStatus.COMPLETED));
        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            RegularCloseBackfillJobConfig.JOB_NAME, 6L, BatchStatus.COMPLETED));

        verify(launchService).launchMarketRefresh();
    }

    @Test
    @DisplayName("[시작이 거부돼도, 그 밖의 오류여도 예외를 밖으로 내보내지 않는다 - 그룹 Job 결과를 바꾸면 안 된다]")
    void launchFailures_areSwallowed() {
        deferral.markRejected();
        given(launchService.recentExecutions(anyInt())).willReturn(List.of());
        given(launchService.launchMarketRefresh())
            .willThrow(new BatchLaunchRejectedException("이미 실행 중"))
            .willThrow(new IllegalStateException("db down"));

        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            PriceResettleJobConfig.JOB_NAME, 5L, BatchStatus.COMPLETED));
        trigger.onPriceScoreJobFinished(new PriceScoreJobFinishedEvent(
            PriceResettleJobConfig.JOB_NAME, 6L, BatchStatus.COMPLETED));
    }

    @Test
    @DisplayName("[거부 기록은 그날만 유효하다 - 다음 날에는 지난 거부로 갱신을 시작하지 않는다]")
    void deferral_isValidOnlyOnTheSameDay() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-08T07:30:00Z"));
        MarketRefreshDeferral sameInstance = new MarketRefreshDeferral(clock);
        sameInstance.markRejected();

        assertThat(sameInstance.isPendingToday()).isTrue();
        clock.advance(Duration.ofDays(1));
        assertThat(sameInstance.isPendingToday()).isFalse();
    }

    private static BatchExecutionView refresh(String status, LocalDateTime endTime) {
        return new BatchExecutionView(1L, 1L, MarketRefreshJobConfig.JOB_NAME, status, status, "",
            endTime.minusMinutes(30), endTime.minusMinutes(30), endTime, List.of());
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
