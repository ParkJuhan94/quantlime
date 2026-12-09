package com.quantlime.batch.price;

import com.quantlime.batch.common.BatchFailureNotifier;
import com.quantlime.batch.market.PriceScoreJobFinishedPublisher;
import com.quantlime.batch.score.ListedStockCodeReader;
import com.quantlime.price.service.RegularCloseBackfillService;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 정규장 종가 소급 확정 Job. 종가를 정규장 마감가로 바꾸기 전에 저장된(또는 재확정·수정주가 복구가 확정을 푼) 국내 일봉 행을 1분봉으로
 * 다시 확정한다. 전종목은 약 1.5시간이라 요청 하나로 붙잡을 수 없고, 서버가 죽으면 처음부터 다시 해야 했다.
 *
 * <ul>
 *   <li>구간은 시작할 때 {@code windowStart}/{@code windowEnd} 파라미터로 고정한다. 실행 중에 "오늘"로 구간을 정하면 다음 날
 *       restart가 구간을 하루 밀어낸다.
 *   <li>단위는 종목이다. restart는 마지막으로 커밋된 청크 다음 종목부터 이어 간다. 새 실행은 처음부터 훑되 이미 확정된 행은 건너뛰어
 *       앞서 실패한 행만 다시 시도한다.
 *   <li>확정·스킵·실패 건수는 종료 설명에 남는다({@link RegularCloseConfirmSteps}).
 * </ul>
 *
 * <p>스코어·가격 배제 그룹({@code BatchJobGroups})에 속한다 - 재확정이 확정 플래그를 푸는 도중 이 Job이 지나가면 확정이 지워진 채
 * 남고, 갱신의 재확정 윈도우와는 같은 행을 쓴다.
 */
@Configuration
@RequiredArgsConstructor
public class RegularCloseBackfillJobConfig {

    public static final String JOB_NAME = "regularCloseBackfillJob";
    public static final String PARAM_WINDOW_START = "windowStart";
    public static final String PARAM_WINDOW_END = "windowEnd";
    public static final String PARAM_STOCK_CODES = "stockCodes";

    static final String STEP_NAME = "regularCloseConfirmStep";

    private final JobRepository jobRepository;
    private final RegularCloseBackfillService regularCloseBackfillService;
    private final BatchFailureNotifier failureNotifier;
    private final PriceScoreJobFinishedPublisher finishedPublisher;

    @Bean
    public Job regularCloseBackfillJob(Step regularCloseConfirmStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
            .listener(failureNotifier)
            .listener(finishedPublisher)
            .start(regularCloseConfirmStep)
            .build();
    }

    @Bean
    public Step regularCloseConfirmStep(ListedStockCodeReader regularCloseBackfillReader,
                                        ItemWriter<String> regularCloseBackfillWriter) {
        return RegularCloseConfirmSteps.step(jobRepository, STEP_NAME, regularCloseBackfillReader,
            regularCloseBackfillWriter);
    }

    /** 종목 코드를 넘기지 않으면 국내 전 상장종목이다. 코드는 쉼표로 이은 문자열 파라미터다. */
    @Bean
    @StepScope
    public ListedStockCodeReader regularCloseBackfillReader(
            @Value("#{jobParameters['" + PARAM_STOCK_CODES + "']}") String stockCodes) {
        List<String> requested = stockCodes == null || stockCodes.isBlank()
            ? List.of()
            : Arrays.stream(stockCodes.split(",")).map(String::trim).filter(code -> !code.isEmpty()).toList();
        return new ListedStockCodeReader(STEP_NAME + "Reader",
            () -> regularCloseBackfillService.resolveTargets(requested));
    }

    @Bean
    @StepScope
    public ItemWriter<String> regularCloseBackfillWriter(
            @Value("#{jobParameters['" + PARAM_WINDOW_START + "']}") String windowStart,
            @Value("#{jobParameters['" + PARAM_WINDOW_END + "']}") String windowEnd,
            @Value("#{stepExecution}") StepExecution stepExecution) {
        return RegularCloseConfirmSteps.writer(regularCloseBackfillService, stepExecution,
            LocalDate.parse(windowStart), LocalDate.parse(windowEnd));
    }
}
