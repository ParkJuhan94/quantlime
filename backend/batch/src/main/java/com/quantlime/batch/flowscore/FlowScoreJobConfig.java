package com.quantlime.batch.flowscore;

import com.quantlime.batch.common.BatchFailureNotifier;
import com.quantlime.batch.score.ListedStockCodeReader;
import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.flowscore.service.FlowScoreService;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.service.StockMasterService;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 수급 점수 Job. 국내 종목을 100개씩 묶어 {@code [from, to]} 날짜의 점수를 계산해 저장한다. 일 배치(18:30 수급 갱신 완료
 * 이벤트, {@link FlowScoreJobTrigger})와 관리자 백필이 같은 Job을 파라미터만 달리해 쓴다 - 일 배치는 하루치, 백필은 과거 구간이다.
 *
 * <p>정책은 {@code ScoreRebuildJobConfig}를 따른다. 트랜잭션 매니저는 {@link ResourcelessTransactionManager}라 quant-engine HTTP
 * 호출이 트랜잭션 밖에서 일어나고, 저장은 {@code StockFlowScoreAppender}가 자체 트랜잭션으로 한다(같은 종목을 다시 써도
 * upsert라 중복이 없다). quant-engine 호출 실패({@link ExternalApiException})는 2회까지 시도하고, 그래도 실패하면 청크를 종목
 * 단위로 다시 써 실패 종목만 skip한다(상한 50). 서킷 OPEN({@link CallNotPermittedException})은 엔진이 죽은 상태라 skip하면
 * 전종목이 비므로 Step을 실패시키고 restart를 기다린다.
 */
@Configuration
@RequiredArgsConstructor
public class FlowScoreJobConfig {

    public static final String JOB_NAME = "flowScoreJob";
    public static final String PARAM_FROM = "from";
    public static final String PARAM_TO = "to";

    private static final String STEP_NAME = "flowScoreStep";
    private static final int CHUNK_SIZE = 100;
    private static final int RETRY_LIMIT = 2;
    private static final int SKIP_LIMIT = 50;

    private final JobRepository jobRepository;
    private final StockMasterService stockMasterService;
    private final FlowScoreService flowScoreService;
    private final BatchFailureNotifier failureNotifier;
    private final FlowScoreResultListener resultListener;

    @Bean
    public Job flowScoreJob(Step flowScoreStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
            .listener(failureNotifier)
            .listener(resultListener)
            .start(flowScoreStep)
            .build();
    }

    // Batch 6에서 chunk(int, PlatformTransactionManager)는 폐기 예정이다. 다른 Job과 같은 이유로 Boot 4 Batch 이전 PR에서 함께 옮긴다
    @Bean
    @SuppressWarnings("removal")
    public Step flowScoreStep(ItemWriter<String> flowScoreWriter) {
        ListedStockCodeReader reader = new ListedStockCodeReader(STEP_NAME + "Reader",
            () -> stockMasterService.getAllListedStocks().stream()
                .filter(stock -> stock.getMarketType().isDomestic())
                .map(Stock::getStockCode)
                .toList());

        return new StepBuilder(STEP_NAME, jobRepository)
            .<String, String>chunk(CHUNK_SIZE, new ResourcelessTransactionManager())
            .reader(reader)
            .writer(flowScoreWriter)
            .faultTolerant()
            .retry(ExternalApiException.class)
            .retryLimit(RETRY_LIMIT)
            .skip(Exception.class)
            .noSkip(CallNotPermittedException.class)
            .skipLimit(SKIP_LIMIT)
            .listener(new FlowScoreSkipListener(STEP_NAME))
            .build();
    }

    @Bean
    @StepScope
    public ItemWriter<String> flowScoreWriter(@Value("#{jobParameters['" + PARAM_FROM + "']}") String from,
                                              @Value("#{jobParameters['" + PARAM_TO + "']}") String to) {
        LocalDate fromDate = LocalDate.parse(from);
        LocalDate toDate = LocalDate.parse(to);
        return chunk -> flowScoreService.recalculateChunk(List.copyOf(chunk.getItems()), fromDate, toDate);
    }
}
