package com.quantlime.batch.common;

import com.quantlime.common.util.SafeExecutor;
import com.quantlime.market.service.MarketDataRefreshService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 기동 직후 네 가지를 한다.
 *
 * <ol>
 *   <li>메타 테이블 누락을 ERROR 로그와 게이지로 드러낸다. 앱은 계속 띄운다 - 배치 하나 때문에 사이트를 내리지 않는다.
 *   <li>서버가 죽어 STARTED로 남은 실행을 FAILED로 정리한다. 안 하면 restart가 "이미 실행 중"으로 막힌다. 백엔드가
 *       단일 인스턴스라는 전제다 - 인스턴스를 늘리면 다른 인스턴스에서 정상 실행 중인 Job을 실패로 만들 수 있다.
 *   <li>갱신 도중 서버가 죽어 남은 전종목 갱신 락을 지운다(같은 전제). 안 하면 바로 뒤에 도는 기동 캐치업이 락에 막혀 실패한다.
 *       중단된 실행이 없어도 지운다 - 종료 중에 Job은 FAILED로 끝났지만 Redis 연결이 먼저 닫혀 락만 남을 수 있다.
 *   <li>이전 갱신의 진행 키를 지운다(같은 전제). 안 하면 끊긴 배치가 토픽에 남긴 메시지를 다 처리한 뒤에야 새 갱신이 시작된다.
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BatchMetadataStartupChecker {

    private final BatchMetadataChecker metadataChecker;
    private final JobRepository jobRepository;
    private final Clock clock;
    private final BatchFailureNotifier failureNotifier;
    private final MarketDataRefreshService marketDataRefreshService;

    // 가장 먼저 돈다 - 기동 캐치업(MarketDataStartupCatchUp)이 Ready 때 시작하는 Job을 "중단된 실행"으로 잘못 정리하지 않게 한다
    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void onReady() {
        List<String> missing = metadataChecker.findMissingTables();
        if (!missing.isEmpty()) {
            log.error("배치 메타 테이블 누락 - Job 실행이 거부됩니다: missing={}", missing);
            return;
        }
        // Spring Batch 6에서 JobExplorer가 폐기되고 조회 메서드가 JobRepository로 합쳐졌다
        for (String jobName : jobRepository.getJobNames()) {
            for (JobExecution execution : jobRepository.findRunningJobExecutions(jobName)) {
                markFailed(execution);
            }
        }
        // Redis 장애가 기동을 막지 않게 한다 - 이 리스너에서 예외가 나가면 앱이 뜨지 못한다
        SafeExecutor.runSafely("고아 갱신 락 해제", marketDataRefreshService::releaseOrphanLock);
        SafeExecutor.runSafely("이전 갱신의 진행 키 정리", marketDataRefreshService::discardOrphanBatches);
    }

    private void markFailed(JobExecution execution) {
        LocalDateTime now = LocalDateTime.now(clock);
        for (StepExecution step : execution.getStepExecutions()) {
            if (step.getStatus().isRunning()) {
                step.setStatus(BatchStatus.FAILED);
                step.setExitStatus(ExitStatus.FAILED.addExitDescription("서버 재기동으로 중단됨"));
                step.setEndTime(now);
                jobRepository.update(step);
            }
        }
        execution.setStatus(BatchStatus.FAILED);
        execution.setExitStatus(ExitStatus.FAILED.addExitDescription("서버 재기동으로 중단됨"));
        execution.setEndTime(now);
        jobRepository.update(execution);
        log.warn("서버 재기동으로 중단된 배치 실행을 FAILED로 정리: jobName={}, executionId={}",
            execution.getJobInstance().getJobName(), execution.getId());
        failureNotifier.notifyInterrupted(execution);
    }
}
