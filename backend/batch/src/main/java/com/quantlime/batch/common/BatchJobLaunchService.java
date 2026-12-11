package com.quantlime.batch.common;

import com.quantlime.batch.common.BatchLaunchRejectedException.Reason;
import com.quantlime.batch.flowscore.FlowScoreJobConfig;
import com.quantlime.batch.market.MarketRefreshJobConfig;
import com.quantlime.batch.price.PriceResettleJobConfig;
import com.quantlime.batch.price.PriceResettleMarket;
import com.quantlime.batch.price.RegularCloseBackfillJobConfig;
import com.quantlime.batch.score.ScoreRebuildJobConfig;
import com.quantlime.common.exception.NotFoundException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.configuration.support.MapJobRegistry;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.stereotype.Service;

/**
 * 배치 Job을 비동기로 시작/재시작한다. 호출자(관리자 API)는 executionId만 받아 바로 돌아가고 진행 상황은 조회 API로 본다 -
 * 스코어 재구성은 1.5시간이 걸려 요청 하나로 붙잡을 수 없다.
 *
 * <p>같은 이름의 Job이 이미 실행 중이면 파라미터가 달라도 시작하지 않는다. Boot가 만드는 기본 JobOperator 대신 전용
 * 비동기 오퍼레이터를 이 클래스 안에서만 쓴다 - 오퍼레이터나 Executor를 빈으로 등록하면 Boot의 기본 자동 구성
 * (applicationTaskExecutor, jobOperator)이 물러나 다른 곳의 동작이 바뀐다. Spring Batch 6에서 JobLauncher·JobExplorer가
 * 폐기돼 시작은 JobOperator, 조회는 JobRepository로 옮겼다(2026-12, Boot 4 이전).
 */
@Slf4j
@Service
public class BatchJobLaunchService {

    private final JobRepository jobRepository;
    private static final int MAX_RECENT_EXECUTIONS = 50;

    private final Map<String, Job> jobsByName = new HashMap<>();
    private final BatchMetadataChecker metadataChecker;
    private final Clock clock;
    private final TaskExecutorJobOperator jobOperator;

    public BatchJobLaunchService(JobRepository jobRepository, List<Job> jobs,
                                 BatchMetadataChecker metadataChecker, Clock clock) {
        this.jobRepository = jobRepository;
        jobs.forEach(job -> jobsByName.put(job.getName(), job));
        this.metadataChecker = metadataChecker;
        this.clock = clock;
        this.jobOperator = new TaskExecutorJobOperator();
        this.jobOperator.setJobRepository(jobRepository);
        // Batch 6의 JobOperator는 JobRegistry가 필수다. start(Job, ...)로 Job을 직접 넘기므로 조회에는 쓰이지 않지만,
        // 빈으로 등록하지 않는 원칙(위 클래스 주석)을 지키려고 이 클래스의 Job들로 채운 전용 레지스트리를 준다
        this.jobOperator.setJobRegistry(registryOf(jobs));
        this.jobOperator.setTaskExecutor(new SimpleAsyncTaskExecutor("batch-launcher-"));
        try {
            this.jobOperator.afterPropertiesSet();
        } catch (Exception e) {
            throw new IllegalStateException("배치 런처 초기화 실패", e);
        }
    }

    private static MapJobRegistry registryOf(List<Job> jobs) {
        MapJobRegistry registry = new MapJobRegistry();
        try {
            for (Job job : jobs) {
                registry.register(job);
            }
        } catch (Exception e) {
            throw new IllegalStateException("배치 Job 레지스트리 초기화 실패", e);
        }
        return registry;
    }

    /** from 이후 스코어를 지우고 전종목을 다시 계산하는 Job을 시작한다. 항상 새 JobInstance다. */
    public long launchScoreRebuild(LocalDate from) {
        return launch(ScoreRebuildJobConfig.JOB_NAME,
            newParameters().addString(ScoreRebuildJobConfig.PARAM_FROM, from.toString()).toJobParameters());
    }

    /** 전종목 가격·스코어 갱신 Job을 시작한다(15:36 스케줄러·기동 캐치업·수동 트리거 공용). 항상 새 JobInstance다. */
    public long launchMarketRefresh() {
        return launch(MarketRefreshJobConfig.JOB_NAME, newParameters().toJobParameters());
    }

    /** market의 전 상장종목을 from~오늘 구간으로 다시 조회해 덮어쓰는 Job을 시작한다(국내는 이어서 정규장 종가를 확정한다). 항상 새 JobInstance다. */
    public long launchPriceResettle(PriceResettleMarket market, LocalDate from) {
        return launch(PriceResettleJobConfig.JOB_NAME, newParameters()
            .addString(PriceResettleJobConfig.PARAM_MARKET, market.name())
            .addString(PriceResettleJobConfig.PARAM_FROM, from.toString())
            .toJobParameters());
    }

    /**
     * 국내 종목의 정규장 종가 소급 확정 Job을 시작한다. 구간은 지금 시각으로 한 번 계산해 파라미터로 고정한다 - 실행 중이나
     * restart 때 다시 계산하면 다음 날 이어서 실행할 때 구간이 밀린다. 종목 코드가 비어 있으면 국내 전종목이다. 항상 새
     * JobInstance다.
     */
    public long launchRegularCloseBackfill(List<String> stockCodes, int days) {
        LocalDate today = LocalDate.now(clock);
        JobParametersBuilder builder = newParameters()
            .addString(RegularCloseBackfillJobConfig.PARAM_WINDOW_START, today.minusDays(days).toString())
            .addString(RegularCloseBackfillJobConfig.PARAM_WINDOW_END, today.minusDays(1).toString());
        if (stockCodes != null && !stockCodes.isEmpty()) {
            builder.addString(RegularCloseBackfillJobConfig.PARAM_STOCK_CODES, String.join(",", stockCodes));
        }
        return launch(RegularCloseBackfillJobConfig.JOB_NAME, builder.toJobParameters());
    }

    /**
     * {@code [from, to]} 날짜의 수급 점수를 계산하는 Job을 시작한다(일 배치는 하루치, 관리자 백필은 과거 구간). 항상 새
     * JobInstance다.
     */
    public long launchFlowScore(LocalDate from, LocalDate to) {
        return launch(FlowScoreJobConfig.JOB_NAME, newParameters()
            .addString(FlowScoreJobConfig.PARAM_FROM, from.toString())
            .addString(FlowScoreJobConfig.PARAM_TO, to.toString())
            .toJobParameters());
    }

    /**
     * 요청 시각 파라미터가 들어간 빌더를 만든다. 이 값이 식별 파라미터라 호출마다 새 JobInstance가 되고, 이어서 실행하는 것은
     * {@link #restart}만 한다.
     */
    public JobParametersBuilder newParameters() {
        return new JobParametersBuilder().addLong("requestedAt", clock.millis());
    }

    /**
     * 이름으로 Job을 찾아 시작한다. 같은 배제 그룹의 Job이 실행 중이거나 메타 테이블이 없으면 시작하지 않는다.
     *
     * <p>{@code synchronized}: 실행 중 확인과 시작 사이에 다른 요청(탭 두 개의 동시 클릭, 스케줄러와 관리자 트리거)이 끼면 둘 다
     * 확인을 통과해 같은 그룹의 Job이 두 개 뜬다. 시작은 실행 행만 만들고 비동기로 넘기므로 잠금 구간이 짧다. 백엔드 단일 인스턴스
     * 전제(BatchMetadataStartupChecker 참고)라 JVM 잠금으로 충분하다.
     */
    public synchronized long launch(String jobName, JobParameters parameters) {
        Job job = requireJob(jobName);
        guardLaunchable(jobName);
        return run(job, parameters);
    }

    /** 실패/중단된 실행을 같은 파라미터로 다시 시작한다 - 완료된 Step은 건너뛰고 끊긴 청크부터 이어 간다. */
    public synchronized long restart(long executionId) {
        JobExecution previous = requireExecution(executionId);
        BatchStatus status = previous.getStatus();
        if (status != BatchStatus.FAILED && status != BatchStatus.STOPPED) {
            throw new BatchLaunchRejectedException(Reason.NOT_RESTARTABLE,
                "재시작할 수 없는 상태입니다: executionId=%d, status=%s".formatted(executionId, status));
        }
        String jobName = previous.getJobInstance().getJobName();
        Job job = requireJob(jobName);
        guardLaunchable(jobName);
        return run(job, previous.getJobParameters());
    }

    public BatchExecutionView getExecution(long executionId) {
        return BatchExecutionView.from(requireExecution(executionId));
    }

    /**
     * 모든 Job의 최근 실행을 만든 시각 내림차순으로 돌려준다(Step 없는 요약). Job마다 최근 {@code limit}개 인스턴스만 읽어 합친 뒤
     * 자르므로, 한 Job의 실행이 많아도 다른 Job의 최근 실행이 밀려나지 않는다.
     */
    public List<BatchExecutionView> recentExecutions(int limit) {
        int size = Math.max(1, Math.min(limit, MAX_RECENT_EXECUTIONS));
        List<JobExecution> executions = new ArrayList<>();
        for (String jobName : jobsByName.keySet()) {
            for (JobInstance instance : jobRepository.getJobInstances(jobName, 0, size)) {
                executions.addAll(jobRepository.getJobExecutions(instance));
            }
        }
        return executions.stream()
            .sorted(Comparator.comparing(JobExecution::getCreateTime).reversed())
            .limit(size)
            .map(BatchExecutionView::summaryFrom)
            .toList();
    }

    private JobExecution requireExecution(long executionId) {
        JobExecution execution = jobRepository.getJobExecution(executionId);
        if (execution == null) {
            throw new NotFoundException(BatchErrorCode.NOT_FOUND_EXECUTION);
        }
        return execution;
    }

    private Job requireJob(String jobName) {
        Job job = jobsByName.get(jobName);
        if (job == null) {
            throw new BatchLaunchRejectedException(Reason.UNAVAILABLE, "지원하지 않는 Job입니다: " + jobName);
        }
        return job;
    }

    private void guardLaunchable(String jobName) {
        metadataChecker.requireComplete();
        for (String exclusive : BatchJobGroups.exclusiveWith(jobName)) {
            if (!jobRepository.findRunningJobExecutions(exclusive).isEmpty()) {
                throw new BatchLaunchRejectedException(Reason.RUNNING,
                    "이미 실행 중인 배치가 있습니다: running=%s, requested=%s".formatted(exclusive, jobName));
            }
        }
    }

    private long run(Job job, JobParameters parameters) {
        try {
            // start(Job, JobParameters)는 폐기된 JobLauncher.run과 같다 - 같은 파라미터의 FAILED/STOPPED 인스턴스면 이어서 실행한다
            JobExecution execution = jobOperator.start(job, parameters);
            log.info("배치 Job 시작: jobName={}, executionId={}", job.getName(), execution.getId());
            return execution.getId();
        } catch (Exception e) {
            throw new BatchLaunchRejectedException(Reason.UNAVAILABLE, "배치 Job을 시작하지 못했습니다: " + e.getMessage(), e);
        }
    }
}
