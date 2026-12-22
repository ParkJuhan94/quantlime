package com.quantlime.batch.market;

import com.quantlime.batch.common.BatchFailureNotifier;
import com.quantlime.market.service.MarketDataRefreshService;
import com.quantlime.market.service.MarketDataRefreshService.RefreshResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.batch.infrastructure.support.transaction.ResourcelessTransactionManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.interceptor.DefaultTransactionAttribute;

/**
 * 전종목 가격·스코어 갱신 Job. 본문은 그대로 {@link MarketDataRefreshService#refreshAllExclusively()}(Kafka fan-out → fan-in
 * 대기 → 정규화)이고, 이 Job은 그 한 번의 실행을 Tasklet 하나로 감싸 실행 이력·실패 알림·이어서 실행을 얻는다(2026-12-07).
 *
 * <p>예전에는 15:36 스케줄러·기동 캐치업·수동 트리거가 서비스를 직접 불러, 고아 락으로 통째로 건너뛰거나 fan-in 대기가 시간
 * 초과돼도 로그 한 줄만 남았다 - 2026-08-25 KOSPI 정지는 3주 뒤 화면에서야 발견됐다. 이제 다음은 Job 실패가 되어
 * {@link BatchFailureNotifier}가 Slack으로 "[배치 실패]"를 보내고 {@code /admin/batch}에 남는다.
 *
 * <ul>
 *   <li>fan-in 대기 시간 초과: 일부 종목이 이번 실행에서 빠졌다. 이어서 실행하면 갭필이 "이미 최신이면 스킵"이라 남은 종목만
 *       외부 API를 부른다.
 *   <li>락 점유: 다른 실행이 {@code lock:market-data-refresh}를 쥐고 있다. Job끼리는 이미 시작 전에 배제되므로, 이 경우는 사실상
 *       갱신 도중 서버가 죽어 남은 고아 락이다. 고아 락은 다음 기동이 지우므로({@code BatchMetadataStartupChecker}) 드물다.
 * </ul>
 *
 * <p>종목별로 삼킨 가격 조회 실패는 Job을 실패시키지 않고 종료 설명에 건수만 남긴다 - 규모는
 * {@code PriceRefreshFailuresSwallowed} 알림이 보고, 산발적 실패(레이트리밋 등)는 다음 날 배치가 다시 채운다.
 *
 * <p>트랜잭션 매니저는 {@link ResourcelessTransactionManager}다 - 최대 100분 걸리는 fan-in 대기 동안 DB 트랜잭션을 붙잡지
 * 않기 위함이고, 저장은 서비스 안의 각 컴포넌트가 자체 트랜잭션으로 한다. 이 매니저를 빈으로 등록하면 JPA 트랜잭션 매니저
 * 자동 구성이 물러나므로 Step 안에서만 만든다({@code ScoreRebuildJobConfig}와 같은 이유).
 *
 * <p>전파는 {@code PROPAGATION_NOT_SUPPORTED}다(2026-12-08 운영 장애) - fan-out 발행 리스너({@code MarketEventPublisher})는
 * {@code @TransactionalEventListener(AFTER_COMMIT, fallbackExecution = true)}라, 기본 전파(REQUIRED)로 실제 트랜잭션이 열려
 * 있으면 발행이 Tasklet 커밋 뒤로 미뤄진다. 그런데 Tasklet은 그 트랜잭션 안에서 fan-in 완료를 기다리므로 한 건도 발행되지
 * 않은 채 100분 타임아웃까지 멈춘다. 실제 트랜잭션 없이 돌리면 Job 도입 전처럼 그 자리에서 발행된다. 트랜잭션 동기화
 * 자체를 끄면({@code SYNCHRONIZATION_NEVER}) Step이 자기 동기화를 등록하지 못하니 전파로 푼다.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class MarketRefreshJobConfig {

    public static final String JOB_NAME = "marketRefreshJob";
    static final String STEP_NAME = "marketRefreshStep";

    private final JobRepository jobRepository;
    private final MarketDataRefreshService marketDataRefreshService;
    private final BatchFailureNotifier failureNotifier;
    private final PriceScoreJobFinishedPublisher finishedPublisher;

    @Bean
    public Job marketRefreshJob(Step marketRefreshStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
            .listener(failureNotifier)
            // 이 Job이 15:36을 넘겨 정기 갱신을 거부시킨 경우에도 끝난 뒤 갱신을 다시 시작할 수 있게 종료를 알린다
            // (MarketRefreshAfterPriceJobTrigger - 예: 장중 재기동의 캐치업 갱신)
            .listener(finishedPublisher)
            .start(marketRefreshStep)
            .build();
    }

    @Bean
    public Step marketRefreshStep() {
        Tasklet tasklet = (contribution, chunkContext) -> {
            RefreshResult result = marketDataRefreshService.refreshAllExclusively()
                .orElseThrow(() -> new IllegalStateException(
                    "다른 실행이 전종목 갱신 락(lock:market-data-refresh)을 쥐고 있어 시작하지 못했습니다 - "
                        + "고아 락이라면 백엔드를 재기동하면 풀리고, 아니면 최대 2시간 뒤 만료됩니다"));
            if (!result.finished()) {
                // 정규화·캐시 무효화 등 후속 작업은 서비스가 이미 마쳤다 - 빠진 종목이 있다는 사실만 실패로 드러낸다
                throw new IllegalStateException("fan-in 대기 시간 초과로 일부 종목이 빠졌습니다: " + result.summary());
            }
            long failed = result.domestic().failed() + result.overseas().failed();
            long completed = result.domestic().completed() + result.overseas().completed();
            // 배치 이력 화면의 Step 쓰기/skip 수 - 쓰기는 성공 종목, skip은 실패로 삼킨 종목
            contribution.incrementWriteCount(completed - failed);
            contribution.incrementWriteSkipCount(failed);
            contribution.setExitStatus(ExitStatus.COMPLETED.addExitDescription(result.summary()));
            log.info("전종목 가격/스코어 갱신 Job 완료: {}", result.summary());
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder(STEP_NAME, jobRepository)
            .tasklet(tasklet, new ResourcelessTransactionManager())
            .transactionAttribute(new DefaultTransactionAttribute(TransactionDefinition.PROPAGATION_NOT_SUPPORTED))
            .build();
    }
}
