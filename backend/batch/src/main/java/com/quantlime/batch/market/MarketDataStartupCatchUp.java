package com.quantlime.batch.market;

import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.common.util.SafeExecutor;
import com.quantlime.price.scheduler.DomesticRegularCloseCaptureScheduler;
import com.quantlime.price.service.OverseasPreviousCloseRefreshService;
import com.quantlime.tradingflow.service.StockInvestorTradingRefreshService;
import java.time.Duration;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

/**
 * 기동 시 시장 데이터 캐치업 - 정규장 종가 캡처 → 해외 전일 종가 선수집 → 전종목 갱신 Job → 종목별 투자자 매매동향 순서로 한
 * 실행기에서 차례로 돈다. 정기 스케줄 시각에 서버가 꺼져 있었으면 그날 갱신이 통째로 빠지는 것을 보완한다(원래 core의
 * {@code StartupCatchUpRunner} 안에 있었고, 2026-12-07 전종목 갱신이 batch 모듈의 Job이 되면서 이쪽으로 옮겼다 - core는 batch에
 * 의존할 수 없다). 각 단계의 순서 근거는 옮기기 전과 같다.
 *
 * <ul>
 *   <li>종가 캡처를 맨 앞에: 갭필이 15:30~15:35 안전 시간대를 통째로 잡아먹어 넘기는 일을 막는다(2026-09-21).
 *   <li>해외 전일 종가를 갭필 전에: 갭필은 국내부터라 해외까지 20분 넘게 걸려, 그 사이 미국 애프터마켓 등락률이 틀린다.
 *   <li>투자자 매매동향을 Job이 끝난 뒤에: 갭필이 거래대금 순위(갱신 순서 기준)를 최신으로 만든 뒤에 돌아야 한다. 그래서 Job을
 *       시작만 하지 않고 끝날 때까지 기다린다 - 옮기기 전에도 갭필이 이 스레드를 그만큼 붙잡았다.
 * </ul>
 *
 * <p>해외 전일 종가와 전종목 갱신은 이번 몫이 아직 끝나지 않았을 때만 돈다({@link MarketRefreshDuePolicy}) - 배포로 재기동할
 * 때마다 전종목을 다시 돌면 그동안 다음 배포가 막힌다. 종가 캡처와 투자자 매매동향은 필요 여부를 스스로 판단하므로 항상 부른다.
 *
 * <p><b>{@code ApplicationRunner}가 아니라 {@link ApplicationReadyEvent} 리스너인 이유</b>: ApplicationRunner는 Ready 이벤트보다
 * 먼저 돈다. 그 시점에 Job을 시작하면 Ready 때 {@code BatchMetadataStartupChecker}가 "서버 재기동으로 중단된 실행"을 정리하면서
 * 방금 시작한 실행까지 FAILED로 만들 수 있다. 체커는 가장 먼저({@link Ordered#HIGHEST_PRECEDENCE}), 이 리스너는 가장 나중에
 * 돌게 순서를 고정했다(같은 이벤트 리스너는 동기로 차례로 실행된다).
 */
@Slf4j
@Component
@Profile("!test")
public class MarketDataStartupCatchUp {

    // 락 TTL(2시간)보다 넉넉히 - 그보다 오래 STARTED면 Job이 멈춘 것이라 기다리지 않고 다음 단계로 넘어간다
    private static final Duration MAX_WAIT = Duration.ofHours(3);

    private final BatchJobLaunchService launchService;
    private final MarketRefreshDuePolicy duePolicy;
    private final DomesticRegularCloseCaptureScheduler domesticRegularCloseCaptureScheduler;
    private final OverseasPreviousCloseRefreshService overseasPreviousCloseRefreshService;
    private final StockInvestorTradingRefreshService stockInvestorTradingRefreshService;
    private final TaskExecutor marketDataCatchUpTaskExecutor;
    private final Duration pollInterval;

    public MarketDataStartupCatchUp(BatchJobLaunchService launchService,
                                    MarketRefreshDuePolicy duePolicy,
                                    DomesticRegularCloseCaptureScheduler domesticRegularCloseCaptureScheduler,
                                    OverseasPreviousCloseRefreshService overseasPreviousCloseRefreshService,
                                    StockInvestorTradingRefreshService stockInvestorTradingRefreshService,
                                    @Qualifier("marketDataCatchUpTaskExecutor") TaskExecutor marketDataCatchUpTaskExecutor,
                                    @Value("${market-refresh.catch-up.poll-interval-ms:10000}") long pollIntervalMs) {
        this.launchService = launchService;
        this.duePolicy = duePolicy;
        this.domesticRegularCloseCaptureScheduler = domesticRegularCloseCaptureScheduler;
        this.overseasPreviousCloseRefreshService = overseasPreviousCloseRefreshService;
        this.stockInvestorTradingRefreshService = stockInvestorTradingRefreshService;
        this.marketDataCatchUpTaskExecutor = marketDataCatchUpTaskExecutor;
        this.pollInterval = Duration.ofMillis(pollIntervalMs);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.LOWEST_PRECEDENCE)
    public void onReady() {
        log.info("기동 시 시장 데이터 캐치업(종가 캡처→해외 전일 종가→전종목 갱신 Job→투자자 매매동향)을 비동기로 트리거합니다");
        marketDataCatchUpTaskExecutor.execute(this::catchUp);
    }

    void catchUp() {
        SafeExecutor.runSafely("기동 시 정규장 종가 캡처(안전 시간대 한정)",
            domesticRegularCloseCaptureScheduler::captureIfWithinStartupSafeWindow);
        if (isRefreshDue()) {
            SafeExecutor.runSafely("기동 시 해외 전일 종가 선수집", overseasPreviousCloseRefreshService::refreshAll);
            SafeExecutor.runSafely("기동 시 가격/스코어 갭필", this::runRefreshJobAndWait);
        } else {
            log.info("기동 시 전종목 갱신 건너뜀: 마지막 장 마감 이후의 갱신이 이미 완료됨");
        }
        SafeExecutor.runSafely("기동 시 종목별 투자자 매매동향 캐치업",
            () -> stockInvestorTradingRefreshService.refreshIfMissed());
    }

    // 이력을 읽지 못하면 갱신한다 - 한 번 더 도는 비용보다 그날 갱신이 빠지는 쪽이 나쁘다
    private boolean isRefreshDue() {
        try {
            return duePolicy.isDue();
        } catch (Exception e) {
            log.warn("기동 시 전종목 갱신 필요 여부 확인 실패, 갱신을 진행합니다: reason={}", e.getMessage(), e);
            return true;
        }
    }

    private void runRefreshJobAndWait() {
        long executionId;
        try {
            executionId = launchService.launchMarketRefresh();
        } catch (BatchLaunchRejectedException e) {
            // 15:36 스케줄러가 먼저 시작한 경우 등 - 그 실행이 이번 몫을 대신한다
            log.info("기동 시 전종목 갱신 Job 스킵: {}", e.getMessage());
            return;
        }
        log.info("기동 시 전종목 갱신 Job 시작, 끝날 때까지 대기: executionId={}", executionId);
        awaitTermination(executionId);
    }

    private void awaitTermination(long executionId) {
        Instant deadline = Instant.now().plus(MAX_WAIT);
        while (true) {
            String status = launchService.getExecution(executionId).status();
            if (!BatchStatus.valueOf(status).isRunning()) {
                log.info("기동 시 전종목 갱신 Job 종료: executionId={}, status={}", executionId, status);
                return;
            }
            if (!Instant.now().isBefore(deadline)) {
                log.warn("기동 시 전종목 갱신 Job 대기 상한 초과, 다음 단계로 진행: executionId={}", executionId);
                return;
            }
            try {
                Thread.sleep(pollInterval.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
