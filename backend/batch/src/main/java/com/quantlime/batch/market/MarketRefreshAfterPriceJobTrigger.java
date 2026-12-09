package com.quantlime.batch.market;

import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.batch.score.ScoreRebuildJobConfig;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 가격·스코어 그룹 Job이 끝났을 때, 오늘 15:36 정기 갱신이 그 Job 때문에 건너뛰어졌다면 갱신을 이어서 시작한다(2026-12-08).
 *
 * <p>그룹 Job(스코어 재구성 1.5시간, 정규장 종가 확정 1.5시간, 가격 재확정 25분 이상)은 서로 배제되는 갱신을 15:36에 막는다.
 * 그날 갱신(가격 갭필·오늘 스코어·정규화·사분면 알림·지수)이 통째로 빠지고 {@link OhlcvCollectorScheduler}는 INFO 로그 한 줄만
 * 남기므로, 화면에서야 알게 된다. Job의 종료 상태는 따지지 않는다 - 실패해도 갱신은 필요하다.
 *
 * <p>시작 조건은 둘 다 맞아야 한다. (1) 오늘 정기 갱신이 거부됐다({@link MarketRefreshDeferral}) - 거부 기록 없이 "오늘 15:36
 * 이후 완료된 갱신이 없다"만 보면 장중에 끝난 복구 Job 뒤에도 매번 갱신이 시작된다. (2) 오늘 15:36 이후 완료된 갱신이 아직 없다 -
 * 이미 다른 경로(기동 캐치업·수동 실행)가 채웠으면 다시 돌지 않는다.
 *
 * <p>스코어 재구성이 COMPLETED로 끝난 경우는 {@link com.quantlime.batch.score.MarketRefreshAfterRebuildTrigger}가 거부 여부와
 * 무관하게 갱신을 시작하므로(재구성은 정규화를 하지 않는다) 여기서는 건너뛴다 - 둘이 겹쳐 시작해 거부 경고가 남는 것을 막는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketRefreshAfterPriceJobTrigger {

    private static final int RECENT_EXECUTION_LIMIT = 50;

    private final BatchJobLaunchService launchService;
    private final MarketRefreshDeferral deferral;
    private final Clock clock;

    @EventListener
    public void onPriceScoreJobFinished(PriceScoreJobFinishedEvent event) {
        if (!deferral.isPendingToday()) {
            return;
        }
        if (ScoreRebuildJobConfig.JOB_NAME.equals(event.jobName()) && event.status() == BatchStatus.COMPLETED) {
            return;
        }
        if (refreshCompletedSinceRegularTime()) {
            deferral.clear();
            return;
        }
        try {
            long executionId = launchService.launchMarketRefresh();
            deferral.clear();
            log.info("15:36 갱신이 건너뛰어져 {} 종료 후 전종목 갱신 Job 시작: finishedExecutionId={}, status={}, executionId={}",
                event.jobName(), event.executionId(), event.status(), executionId);
        } catch (BatchLaunchRejectedException e) {
            log.warn("15:36 갱신이 건너뛰어져 {} 종료 후 갱신을 시작하려 했으나 거부됨 - 데이터 복구 3번으로 직접 실행 필요: "
                + "finishedExecutionId={}, reason={}", event.jobName(), event.executionId(), e.getMessage());
        } catch (Exception e) {
            log.error("15:36 갱신이 건너뛰어져 {} 종료 후 갱신 시작 실패 - 데이터 복구 3번으로 직접 실행 필요: "
                + "finishedExecutionId={}, reason={}", event.jobName(), event.executionId(), e.getMessage(), e);
        }
    }

    private boolean refreshCompletedSinceRegularTime() {
        LocalDateTime regularTime = LocalDateTime.of(LocalDate.now(clock), OhlcvCollectorScheduler.REGULAR_REFRESH_TIME);
        return launchService.recentExecutions(RECENT_EXECUTION_LIMIT).stream()
            .filter(view -> MarketRefreshJobConfig.JOB_NAME.equals(view.jobName()))
            .filter(view -> BatchStatus.COMPLETED.name().equals(view.status()))
            .map(BatchExecutionView::endTime)
            .anyMatch(endTime -> endTime != null && !endTime.isBefore(regularTime));
    }
}
