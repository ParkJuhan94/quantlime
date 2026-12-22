package com.quantlime.batch.score;

import com.quantlime.batch.common.BatchFailureNotifier;
import com.quantlime.batch.market.PriceScoreJobFinishedPublisher;
import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.score.service.ScoreService;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.service.StockMasterService;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 스코어 재구성 Job. 전 상장종목을 다시 계산해 from 이후를 덮어쓴다({@code ScoreAppender#overwriteFrom}). 먼저 전부
 * 지우던 단계는 뺐다(2026-12-22) - 도는 동안 랭킹과 상세 점수가 비고, 재계산 대상이 아닌 상장폐지 종목의 이력까지 사라졌다.
 * 중간에 끊겨도 아직 처리하지 않은 종목은 이전 점수를 그대로 보여 주고, restart가 끊긴 청크부터 이어 한다.
 *
 * <p>{@code domesticScoreRecalcStep} → {@code overseasScoreRecalcStep} 순서로 100종목씩 처리한다.
 *
 * <p>재계산 Step의 트랜잭션 매니저는 {@link ResourcelessTransactionManager}다 - quant-engine HTTP 호출을 트랜잭션 밖에서
 * 수행한다는 ScoreService의 원칙을 지키려는 것이고, 저장은 {@code ScoreAppender#overwriteFrom}이 자체 트랜잭션으로 한다.
 * 같은 종목을 다시 써도 덮어쓰기라 중복이 생기지 않는다. 이 매니저를 빈으로 등록하면 JPA 트랜잭션 매니저의
 * 자동 구성이 물러나므로 Step 안에서만 직접 만든다.
 *
 * <p>실패 정책: quant-engine 호출 실패({@link ExternalApiException})는 2회까지 시도하고, 그래도 실패하면 청크를
 * 종목 단위로 다시 써 보며 실패 종목만 skip한다(상한 50). 서킷 OPEN({@link CallNotPermittedException})은 엔진이 죽은
 * 상태라 skip하면 전종목이 갱신되지 않으므로 Step을 실패시키고 restart를 기다린다.
 *
 * <p>COMPLETED로 끝나면(restart로 이어 끝낸 경우 포함) {@link ScoreRebuildCompletedEvent}를 발행해 전종목 갱신을 이어서 시작한다 -
 * {@link MarketRefreshAfterRebuildTrigger} 참고.
 */
@Configuration
@RequiredArgsConstructor
public class ScoreRebuildJobConfig {

    public static final String JOB_NAME = "scoreRebuildJob";
    public static final String PARAM_FROM = "from";

    private static final int CHUNK_SIZE = 100;
    private static final int RETRY_LIMIT = 2;
    private static final int SKIP_LIMIT = 50;

    private final JobRepository jobRepository;
    private final StockMasterService stockMasterService;
    private final ScoreService scoreService;
    private final BatchFailureNotifier failureNotifier;
    private final ApplicationEventPublisher eventPublisher;
    private final PriceScoreJobFinishedPublisher finishedPublisher;

    @Bean
    public Job scoreRebuildJob(Step domesticScoreRecalcStep, Step overseasScoreRecalcStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
            .listener(failureNotifier)
            .listener(completionPublisher())
            .listener(finishedPublisher)
            .start(domesticScoreRecalcStep)
            .next(overseasScoreRecalcStep)
            .build();
    }

    private JobExecutionListener completionPublisher() {
        return new JobExecutionListener() {
            @Override
            public void afterJob(JobExecution jobExecution) {
                if (jobExecution.getStatus() == BatchStatus.COMPLETED) {
                    eventPublisher.publishEvent(new ScoreRebuildCompletedEvent(jobExecution.getId()));
                }
            }
        };
    }

    @Bean
    @StepScope
    public ItemWriter<String> domesticScoreRebuildWriter(@Value("#{jobParameters['" + PARAM_FROM + "']}") String from) {
        LocalDate fromDate = LocalDate.parse(from);
        return chunk -> scoreService.rebuildDomesticScoresChunk(List.copyOf(chunk.getItems()), fromDate);
    }

    @Bean
    @StepScope
    public ItemWriter<String> overseasScoreRebuildWriter(@Value("#{jobParameters['" + PARAM_FROM + "']}") String from) {
        LocalDate fromDate = LocalDate.parse(from);
        return chunk -> scoreService.rebuildOverseasScoresChunk(List.copyOf(chunk.getItems()), fromDate);
    }

    @Bean
    public Step domesticScoreRecalcStep(ItemWriter<String> domesticScoreRebuildWriter) {
        return recalcStep("domesticScoreRecalcStep", stock -> stock.getMarketType().isDomestic(),
            domesticScoreRebuildWriter);
    }

    @Bean
    public Step overseasScoreRecalcStep(ItemWriter<String> overseasScoreRebuildWriter) {
        return recalcStep("overseasScoreRecalcStep", stock -> !stock.getMarketType().isDomestic(),
            overseasScoreRebuildWriter);
    }

    // Batch 6에서 chunk(int, PlatformTransactionManager)는 폐기 예정이다. 대체 API(chunk(int))는 새 청크 구현(ChunkOrientedStep)으로
    // skip/retry 처리가 바뀌므로, 운영 데이터를 다루는 이 Step은 Boot 4 이전과 분리해 별도 PR에서 옮긴다(2026-12)
    @SuppressWarnings("removal")
    private Step recalcStep(String stepName, Predicate<Stock> marketFilter, ItemWriter<String> writer) {
        ListedStockCodeReader reader = new ListedStockCodeReader(stepName + "Reader",
            () -> stockMasterService.getAllListedStocks().stream()
                .filter(marketFilter)
                .map(Stock::getStockCode)
                .toList());

        return new StepBuilder(stepName, jobRepository)
            .<String, String>chunk(CHUNK_SIZE, new ResourcelessTransactionManager())
            .reader(reader)
            .writer(writer)
            .faultTolerant()
            .retry(ExternalApiException.class)
            .retryLimit(RETRY_LIMIT)
            .skip(Exception.class)
            .noSkip(CallNotPermittedException.class)
            .skipLimit(SKIP_LIMIT)
            .listener(new ScoreRebuildSkipListener(stepName))
            .build();
    }
}
