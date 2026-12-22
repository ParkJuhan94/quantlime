package com.quantlime.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import com.quantlime.backtest.implement.BacktestReader;
import com.quantlime.backtest.service.BacktestDatasetPreparationService;
import com.quantlime.backtest.service.BacktestService;
import com.quantlime.backtest.service.BacktestUniverseService;
import com.quantlime.backtest.service.CrossSectionalBacktestService;
import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.market.MarketRefreshJobConfig;
import com.quantlime.batch.score.ScoreRebuildJobConfig;
import com.quantlime.flowscore.service.FlowScoreService;
import com.quantlime.infra.slack.SlackWebhookClient;
import com.quantlime.market.service.MarketDataRefreshService;
import com.quantlime.market.service.MarketDataRefreshService.GroupResult;
import com.quantlime.market.service.MarketDataRefreshService.RefreshResult;
import com.quantlime.price.service.DailyPriceResettlementService;
import com.quantlime.price.service.RegularCloseBackfillService;
import com.quantlime.score.implement.ScoreAppender;
import com.quantlime.score.service.ScoreService;
import com.quantlime.stock.service.StockMasterService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;

/**
 * 실제 MySQL(Testcontainers)에 Batch 메타 테이블을 만들어 Job을 끝까지 돌려 보는 통합 테스트의 공통 베이스. core 서비스는
 * 전부 mock이라 quant-engine·Toss·스코어/백테스트 테이블은 쓰지 않는다. {@code @MockitoBean} 조합을 이 클래스에 모아 서브클래스가
 * 같은 컨텍스트를 재사용하게 한다(조합이 다르면 컨텍스트가 새로 뜬다).
 *
 * <p>컨테이너는 클래스마다 새로 띄우지 않고 JVM에서 한 번만 띄운다 - 컨텍스트가 캐시되는 동안 컨테이너가 바뀌면 안 된다.
 *
 * <p>{@code test} 프로파일은 기동 캐치업({@code MarketDataStartupCatchUp}, {@code @Profile("!test")})을 빼려는 것이다 - 켜져
 * 있으면 컨텍스트가 뜨자마자 전종목 갱신 Job을 시작한다.
 */
@SpringBootTest(classes = BatchIntegrationTestSupport.TestApp.class)
@ActiveProfiles("test")
public abstract class BatchIntegrationTestSupport {

    protected static final MySQLContainer<?> MYSQL;

    static {
        MYSQL = new MySQLContainer<>("mysql:8.0.36")
            .withDatabaseName("quantlime_batch_test").withUsername("test").withPassword("test");
        MYSQL.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.batch.jdbc.initialize-schema", () -> "always");
        // 운영(application.yml)과 같은 스키마 스크립트 - Batch 6 시퀀스 이름 변경(RENAME)을 포함한다
        registry.add("spring.batch.jdbc.schema", () -> "classpath:batch/schema-mysql.sql");
        registry.add("spring.batch.job.enabled", () -> "false");
    }

    @Configuration
    @EnableAutoConfiguration
    @ComponentScan("com.quantlime.batch")
    static class TestApp {

        @Bean
        Clock clock() {
            return Clock.systemDefaultZone();
        }

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @MockitoBean
    protected StockMasterService stockMasterService;
    @MockitoBean
    protected ScoreService scoreService;
    @MockitoBean
    protected ScoreAppender scoreAppender;
    @MockitoBean
    protected FlowScoreService flowScoreService;
    @MockitoBean
    protected BacktestDatasetPreparationService datasetPreparationService;
    @MockitoBean
    protected BacktestService backtestService;
    @MockitoBean
    protected BacktestUniverseService universeService;
    @MockitoBean
    protected CrossSectionalBacktestService crossSectionalService;
    @MockitoBean
    protected BacktestReader backtestReader;
    @MockitoBean
    protected SlackWebhookClient slackWebhookClient;
    @MockitoBean
    protected MarketDataRefreshService marketDataRefreshService;
    @MockitoBean
    protected DailyPriceResettlementService resettlementService;
    @MockitoBean
    protected RegularCloseBackfillService regularCloseBackfillService;

    @Autowired
    protected BatchJobLaunchService launchService;

    /**
     * 스코어 재구성이 끝나면 전종목 갱신 Job이 이어서 시작된다({@code MarketRefreshAfterRebuildTrigger}). 갱신이 실패하면 Slack 알림이
     * 나가 알림 건수를 세는 테스트가 흔들리므로 기본은 정상 완료로 둔다 - 갱신 자체를 검증하는 테스트는 다시 스텁한다.
     */
    @BeforeEach
    void stubFollowUpRefreshCompletes() {
        given(marketDataRefreshService.refreshAllExclusively()).willReturn(Optional.of(
            new RefreshResult(new GroupResult(0, 0, 0, true), new GroupResult(0, 0, 0, true))));
    }

    /** 수급 점수 Job은 저장된 행이 0이면 Slack 경고를 보낸다 - 같은 이유로 기본은 저장된 행이 있는 것으로 둔다. */
    @BeforeEach
    void stubFlowScoreRowsExist() {
        given(flowScoreService.countCalculatedBetween(any(), any())).willReturn(1L);
    }

    /**
     * 종료 시각이 저장될 때까지 기다린다 - 상태만 보면 저장 전에 다음 실행을 시작해 "이미 실행 중"으로 오인될 수 있다. 스코어 재구성이
     * COMPLETED면 이어서 시작된 전종목 갱신이 끝날 때까지도 기다린다 - 두 Job은 서로 배제돼, 남겨 두면 다음 테스트의 시작이 거부된다.
     */
    protected BatchExecutionView runToEnd(long executionId) {
        BatchExecutionView view = awaitEnd(executionId);
        if (ScoreRebuildJobConfig.JOB_NAME.equals(view.jobName()) && "COMPLETED".equals(view.status())) {
            awaitEnd(awaitFollowUpRefresh(executionId));
        }
        return view;
    }

    /** 이 재구성 실행 뒤에 시작된 전종목 갱신 실행의 id. 실행 id는 시퀀스라 나중에 만든 실행이 더 크다. */
    protected long awaitFollowUpRefresh(long rebuildExecutionId) {
        return await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(100))
            .until(() -> launchService.recentExecutions(50).stream()
                .filter(view -> MarketRefreshJobConfig.JOB_NAME.equals(view.jobName()))
                .filter(view -> view.executionId() > rebuildExecutionId)
                .map(BatchExecutionView::executionId)
                .findFirst(), Optional::isPresent)
            .orElseThrow();
    }

    private BatchExecutionView awaitEnd(long executionId) {
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(100)).untilAsserted(() -> {
            BatchExecutionView view = launchService.getExecution(executionId);
            assertThat(view.endTime()).isNotNull();
            assertThat(view.status()).isIn("COMPLETED", "FAILED", "STOPPED");
        });
        return launchService.getExecution(executionId);
    }
}
