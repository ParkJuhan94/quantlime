package com.quantlime.batch.price;

import com.quantlime.price.dto.RegularCloseBackfillResult;
import com.quantlime.price.service.RegularCloseBackfillService;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.item.ItemReader;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.support.transaction.ResourcelessTransactionManager;

/**
 * 정규장 종가 확정 Step의 공통 부분. 단독 Job({@code regularCloseBackfillJob})과 가격 재확정 Job 안의 국내 종가 확정 Step이 같은
 * 쓰기·집계를 쓴다. 대상 종목과 구간만 Job마다 다르다.
 *
 * <p>단위는 종목이다. {@code RegularCloseCollector#backfillOne}은 외부 호출 실패를 삼켜 결과(확정·스킵·실패)로만 돌려주므로,
 * 건수는 Step ExecutionContext에 누적해 종료 설명에 남기고 COMPLETED로 끝낸다 - 전종목 갱신 Job이 삼킨 종목 실패를 다루는
 * 방식과 같다. 확정은 되돌릴 수 없는 실제 저장이라, 실패한 청크를 restart해도 이미 확정된 행은 후보에서 빠져 건수가 이중으로
 * 잡히지 않는다.
 *
 * <p>트랜잭션 매니저는 {@link ResourcelessTransactionManager}다 - 저장은 수집기 안의 종목별 트랜잭션이다
 * ({@code ScoreRebuildJobConfig}와 같은 이유).
 */
final class RegularCloseConfirmSteps {

    static final int CHUNK_SIZE = 10;
    static final int SKIP_LIMIT = 50;

    private static final String CONFIRMED = "regularClose.confirmed";
    private static final String SKIPPED = "regularClose.skipped";
    private static final String FAILED = "regularClose.failed";

    private RegularCloseConfirmSteps() {
    }

    /** 종목마다 {@code [windowStart, windowEnd]}의 미확정 행을 확정하고 결과를 Step ExecutionContext에 누적한다. */
    static ItemWriter<String> writer(RegularCloseBackfillService service, StepExecution stepExecution,
                                     LocalDate windowStart, LocalDate windowEnd) {
        return chunk -> {
            ExecutionContext context = stepExecution.getExecutionContext();
            for (String stockCode : chunk.getItems()) {
                RegularCloseBackfillResult result = service.backfillStock(stockCode, windowStart, windowEnd);
                // 종목마다 바로 누적한다 - 확정은 이미 저장된 사실이라 뒤 종목에서 청크가 실패해도 되돌릴 이유가 없다
                context.putLong(CONFIRMED, context.getLong(CONFIRMED, 0L) + result.confirmed());
                context.putLong(SKIPPED, context.getLong(SKIPPED, 0L) + result.skipped());
                context.putLong(FAILED, context.getLong(FAILED, 0L) + result.failed());
            }
        };
    }

    // Batch 6에서 chunk(int, PlatformTransactionManager)는 폐기 예정이다. 다른 Job과 같은 이유로 ChunkOrientedStep 전환 PR에서
    // 함께 옮긴다(2026-12)
    @SuppressWarnings("removal")
    static Step step(JobRepository jobRepository, String stepName, ItemReader<String> reader,
                     ItemWriter<String> writer) {
        return new StepBuilder(stepName, jobRepository)
            .<String, String>chunk(CHUNK_SIZE, new ResourcelessTransactionManager())
            .reader(reader)
            .writer(writer)
            .faultTolerant()
            .skip(Exception.class)
            // 서킷 OPEN은 skip하지 않는다 - 시세 서버가 죽은 상태라 skip하면 전종목이 빈다. 지금은 수집기가 외부 호출 예외를 삼켜 닿지 않지만
            // 다른 Job과 같은 정책을 지켜 두면 서비스가 바뀌어도 조용히 빈 채로 끝나지 않는다
            .noSkip(CallNotPermittedException.class)
            .skipLimit(SKIP_LIMIT)
            .listener(new PriceJobSkipListener(stepName))
            .listener(summaryListener())
            .build();
    }

    private static StepExecutionListener summaryListener() {
        return new StepExecutionListener() {
            @Override
            @Nullable
            public ExitStatus afterStep(StepExecution stepExecution) {
                if (stepExecution.getStatus() != BatchStatus.COMPLETED) {
                    return null;
                }
                ExecutionContext context = stepExecution.getExecutionContext();
                String summary = "확정 %d · 스킵 %d · 실패 %d".formatted(context.getLong(CONFIRMED, 0L),
                    context.getLong(SKIPPED, 0L), context.getLong(FAILED, 0L));
                return stepExecution.getExitStatus().addExitDescription(summary);
            }
        };
    }
}
