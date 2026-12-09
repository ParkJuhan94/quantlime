package com.quantlime.batch.price;

import com.quantlime.batch.common.BatchFailureNotifier;
import com.quantlime.batch.market.PriceScoreJobFinishedPublisher;
import com.quantlime.batch.score.ListedStockCodeReader;
import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.price.service.DailyPriceResettlementService;
import com.quantlime.price.service.RegularCloseBackfillService;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemReader;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 가격 재확정 Job. 전 상장종목의 {@code from~오늘} 구간을 외부에서 다시 조회해 덮어쓴다 - 장중 값이 굳은 기존 오염을 고치는 관리자
 * 복구 도구다. 전종목은 25분 이상이라 nginx 읽기 제한(60초)에 끊기고, 서버가 죽으면 처음부터 다시 해야 했다.
 *
 * <p>Step 순서는 {@code domesticResettleStep → regularCloseConfirmStep → overseasResettleStep}이다. 국내 재확정이 정규장 종가
 * 확정 플래그를 풀어 종가가 NXT 포함 값으로 바뀌므로, 같은 Job 안에서 곧바로 국내 종가를 다시 확정한다(관리자가 6번 카드를 따로
 * 돌려야 했던 수동 단계를 없앴다). 시장이 빠진 Step은 reader가 빈 목록을 돌려 읽기 0건으로 끝난다 - 분기보다 단순하고 이력
 * 화면에서 세 Step이 늘 보인다. 종가 확정 구간은 {@code from}부터 요청일 전날까지이고, 요청일은 {@code requestedAt}에서 구해
 * restart가 다음 날 이뤄져도 밀리지 않는다.
 *
 * <p>단위는 종목, 청크는 10종목이다. restart는 마지막으로 커밋된 청크 다음 종목부터 이어 간다. 청크를 작게 잡는 이유: 결함 허용
 * Writer는 예외가 나면 그 청크를 종목 하나씩 다시 쓰는데, 덮어쓰기라 결과는 같아도 성공한 종목의 외부 호출이 반복되므로 반복 상한을
 * 9종목으로 묶는다.
 *
 * <p>실패 정책은 다른 Job과 같다. 외부 API 실패({@link ExternalApiException})는 2회까지 시도하고, 그래도 실패하면 그 종목만
 * skip한다(상한 50). 이전에는 종목 실패를 개수 제한 없이 삼켜 토스가 통째로 죽어도 "처리 0건 완료"가 됐다. 서킷 OPEN
 * ({@link CallNotPermittedException})은 skip하면 전종목이 비므로 Step을 실패시켜 Slack으로 알리고 restart를 기다린다.
 */
@Configuration
@RequiredArgsConstructor
public class PriceResettleJobConfig {

    public static final String JOB_NAME = "priceResettleJob";
    public static final String PARAM_MARKET = "market";
    public static final String PARAM_FROM = "from";

    static final String DOMESTIC_STEP = "domesticResettleStep";
    static final String OVERSEAS_STEP = "overseasResettleStep";
    static final String CONFIRM_STEP = "resettleRegularCloseConfirmStep";

    private static final int CHUNK_SIZE = 10;
    private static final int RETRY_LIMIT = 2;
    private static final int SKIP_LIMIT = 50;

    private final JobRepository jobRepository;
    private final DailyPriceResettlementService resettlementService;
    private final RegularCloseBackfillService regularCloseBackfillService;
    private final BatchFailureNotifier failureNotifier;
    private final PriceScoreJobFinishedPublisher finishedPublisher;
    private final Clock clock;

    @Bean
    public Job priceResettleJob(Step domesticResettleStep, Step resettleRegularCloseConfirmStep,
                                Step overseasResettleStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
            .listener(failureNotifier)
            .listener(finishedPublisher)
            .listener(confirmSummaryListener())
            .start(domesticResettleStep)
            .next(resettleRegularCloseConfirmStep)
            .next(overseasResettleStep)
            .build();
    }

    /**
     * Job의 종료 설명은 마지막 Step(해외 재확정)의 것이라 중간의 국내 종가 확정 건수가 가려진다 - 화면에서 보이도록 Job 종료 설명에 옮겨
     * 붙인다. Spring Batch 6은 종료 상태를 저장한 뒤 afterJob을 부르므로 다시 저장한다. restart가 이미 끝난 확정 Step을 건너뛴
     * 경우에는 이번 실행에 그 Step이 없어 붙지 않는다(앞선 실행의 이력에 남아 있다).
     */
    private JobExecutionListener confirmSummaryListener() {
        return new JobExecutionListener() {
            @Override
            public void afterJob(JobExecution jobExecution) {
                jobExecution.getStepExecutions().stream()
                    .filter(step -> CONFIRM_STEP.equals(step.getStepName()))
                    .map(step -> step.getExitStatus().getExitDescription())
                    .filter(description -> !description.isBlank())
                    .findFirst()
                    .ifPresent(description -> {
                        jobExecution.setExitStatus(
                            jobExecution.getExitStatus().addExitDescription("국내 종가 확정 " + description));
                        jobRepository.update(jobExecution);
                    });
            }
        };
    }

    @Bean
    public Step domesticResettleStep(ListedStockCodeReader domesticResettleReader,
                                     ItemWriter<String> domesticResettleWriter) {
        return resettleStep(DOMESTIC_STEP, domesticResettleReader, domesticResettleWriter);
    }

    @Bean
    public Step overseasResettleStep(ListedStockCodeReader overseasResettleReader,
                                     ItemWriter<String> overseasResettleWriter) {
        return resettleStep(OVERSEAS_STEP, overseasResettleReader, overseasResettleWriter);
    }

    @Bean
    public Step resettleRegularCloseConfirmStep(ListedStockCodeReader resettleRegularCloseReader,
                                                ItemWriter<String> resettleRegularCloseWriter) {
        return RegularCloseConfirmSteps.step(jobRepository, CONFIRM_STEP, resettleRegularCloseReader,
            resettleRegularCloseWriter);
    }

    @Bean
    @StepScope
    public ListedStockCodeReader domesticResettleReader(@Value("#{jobParameters['" + PARAM_MARKET + "']}") String market) {
        return reader(DOMESTIC_STEP, PriceResettleMarket.valueOf(market).includesDomestic(),
            () -> resettlementService.listedStockCodes(true));
    }

    @Bean
    @StepScope
    public ListedStockCodeReader overseasResettleReader(@Value("#{jobParameters['" + PARAM_MARKET + "']}") String market) {
        return reader(OVERSEAS_STEP, PriceResettleMarket.valueOf(market).includesOverseas(),
            () -> resettlementService.listedStockCodes(false));
    }

    /** 종가 확정 대상은 국내 재확정과 같은 종목이다 - 해외만 재확정하면 비어 있다. */
    @Bean
    @StepScope
    public ListedStockCodeReader resettleRegularCloseReader(
            @Value("#{jobParameters['" + PARAM_MARKET + "']}") String market) {
        return reader(CONFIRM_STEP, PriceResettleMarket.valueOf(market).includesDomestic(),
            () -> resettlementService.listedStockCodes(true));
    }

    @Bean
    @StepScope
    public ItemWriter<String> domesticResettleWriter(@Value("#{jobParameters['" + PARAM_FROM + "']}") String from) {
        return resettleWriter(true, LocalDate.parse(from));
    }

    @Bean
    @StepScope
    public ItemWriter<String> overseasResettleWriter(@Value("#{jobParameters['" + PARAM_FROM + "']}") String from) {
        return resettleWriter(false, LocalDate.parse(from));
    }

    @Bean
    @StepScope
    public ItemWriter<String> resettleRegularCloseWriter(
            @Value("#{jobParameters['" + PARAM_FROM + "']}") String from,
            @Value("#{jobParameters['requestedAt']}") Long requestedAt,
            @Value("#{stepExecution}") StepExecution stepExecution) {
        LocalDate requestedDate = LocalDate.ofInstant(Instant.ofEpochMilli(requestedAt), clock.getZone());
        return RegularCloseConfirmSteps.writer(regularCloseBackfillService, stepExecution, LocalDate.parse(from),
            requestedDate.minusDays(1));
    }

    private static ListedStockCodeReader reader(String stepName, boolean included, Supplier<List<String>> codes) {
        return new ListedStockCodeReader(stepName + "Reader", () -> included ? codes.get() : List.of());
    }

    private ItemWriter<String> resettleWriter(boolean domestic, LocalDate from) {
        return chunk -> {
            for (String stockCode : chunk.getItems()) {
                resettlementService.resettleOne(domestic, stockCode, from);
                pauseBetweenStocks();
            }
        };
    }

    // 종목 간 딜레이로 토스 레이트리밋을 넘지 않는다. 인터럽트(서버 종료)는 Step을 실패시켜 restart가 이어받게 한다
    private static void pauseBetweenStocks() {
        try {
            Thread.sleep(DailyPriceResettlementService.INTER_STOCK_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("가격 재확정 중단: 인터럽트 발생", e);
        }
    }

    // Batch 6에서 chunk(int, PlatformTransactionManager)는 폐기 예정이다. 다른 Job과 같은 이유로 ChunkOrientedStep 전환 PR에서
    // 함께 옮긴다(2026-12)
    @SuppressWarnings("removal")
    private Step resettleStep(String stepName, ItemReader<String> reader, ItemWriter<String> writer) {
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
            .listener(new PriceJobSkipListener(stepName))
            .build();
    }
}
