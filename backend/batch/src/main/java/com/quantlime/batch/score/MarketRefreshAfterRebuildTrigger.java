package com.quantlime.batch.score;

import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 스코어 재구성이 끝나면 전종목 갱신 Job을 이어서 시작한다(2026-12-08).
 *
 * <ul>
 *   <li>재구성은 정규화·랭킹 캐시 무효화를 하지 않는다 - 갱신이 이어져야 재구성된 스코어로 오늘 백분위가 다시 매겨진다.
 *   <li>두 Job은 서로 배제돼({@code BatchJobGroups}) 재구성이 15:36을 넘기면 그날 정기 갱신이 건너뛰어진다 - 이 갱신이 그 몫을 대신한다.
 * </ul>
 *
 * <p>재구성 Job의 {@code afterJob}(Job 스레드)에서 동기로 불린다. Spring Batch 6은 종료 상태를 저장한 뒤 {@code afterJob}을
 * 부르므로(6.0.6 확인, {@code ScoreRebuildJobTest}가 고정) 이 시점에 재구성은 이미 실행 중이 아니고 시작 가드를 통과한다.
 * 재구성이 장중에 끝나면 장중 일봉으로 갱신되는데, 기동 캐치업과 같은 동작이고 15:36 정기 실행이 마감 기준으로 다시 계산한다.
 * 시작 실패는 재구성 결과를 바꾸지 않도록 삼키고 로그만 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketRefreshAfterRebuildTrigger {

    private final BatchJobLaunchService launchService;

    @EventListener
    public void onScoreRebuildCompleted(ScoreRebuildCompletedEvent event) {
        try {
            long executionId = launchService.launchMarketRefresh();
            log.info("스코어 재구성 완료 후 전종목 갱신 Job 시작: rebuildExecutionId={}, executionId={}",
                event.executionId(), executionId);
        } catch (BatchLaunchRejectedException e) {
            log.warn("스코어 재구성 완료 후 전종목 갱신 Job을 시작하지 못함 - 데이터 복구 3번으로 직접 실행 필요: "
                + "rebuildExecutionId={}, reason={}", event.executionId(), e.getMessage());
        } catch (Exception e) {
            log.error("스코어 재구성 완료 후 전종목 갱신 Job 시작 실패 - 데이터 복구 3번으로 직접 실행 필요: "
                + "rebuildExecutionId={}, reason={}", event.executionId(), e.getMessage(), e);
        }
    }
}
