package com.quantlime.common.startup;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.market.service.MarketDataRefreshService;
import com.quantlime.price.scheduler.DomesticRegularCloseCaptureScheduler;
import com.quantlime.price.service.OverseasPreviousCloseRefreshService;
import com.quantlime.telegramfeed.service.TelegramCollectionFacade;
import com.quantlime.telegramfeed.service.TelegramDigestGenerationFacade;
import com.quantlime.telegramfeed.service.TelegramPostRetentionService;
import com.quantlime.tradingflow.service.StockInvestorTradingRefreshService;
import com.quantlime.videofeed.service.FeedCollectionFacade;
import com.quantlime.videofeed.service.SummaryCollectionFacade;
import com.quantlime.videofeed.service.TranscriptCollectionFacade;
import com.quantlime.videofeed.service.VideoRetentionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class StartupCatchUpRunnerTest {

    @Mock
    private MarketDataRefreshService marketDataRefreshService;

    @Mock
    private StockInvestorTradingRefreshService stockInvestorTradingRefreshService;

    @Mock
    private DomesticRegularCloseCaptureScheduler domesticRegularCloseCaptureScheduler;

    @Mock
    private OverseasPreviousCloseRefreshService overseasPreviousCloseRefreshService;

    @Mock
    private FeedCollectionFacade feedCollectionFacade;

    @Mock
    private TranscriptCollectionFacade transcriptCollectionFacade;

    @Mock
    private SummaryCollectionFacade summaryCollectionFacade;

    @Mock
    private VideoRetentionService videoRetentionService;

    @Mock
    private TelegramCollectionFacade telegramCollectionFacade;

    @Mock
    private TelegramDigestGenerationFacade telegramDigestGenerationFacade;

    @Mock
    private TelegramPostRetentionService telegramPostRetentionService;

    @Mock
    private TaskExecutor marketDataCatchUpTaskExecutor;

    @Mock
    private TaskExecutor videoFeedCatchUpTaskExecutor;

    @Mock
    private TaskExecutor telegramFeedCatchUpTaskExecutor;

    // @InjectMocks의 생성자 주입은 타입이 같은 목(TaskExecutor)이 여러 개면
    // 이름이 아니라 타입만으로 매칭을 시도하다 서로 잘못 엮일 수 있어
    // (MarketDataRefreshServiceTest와 동일한 함정), 여기서는 명시적으로
    // 생성자를 호출한다.
    private StartupCatchUpRunner startupCatchUpRunner;

    @BeforeEach
    void setUp() {
        startupCatchUpRunner = new StartupCatchUpRunner(
            marketDataRefreshService, stockInvestorTradingRefreshService, domesticRegularCloseCaptureScheduler,
            overseasPreviousCloseRefreshService, feedCollectionFacade,
            transcriptCollectionFacade, summaryCollectionFacade, videoRetentionService,
            telegramCollectionFacade, telegramDigestGenerationFacade, telegramPostRetentionService,
            marketDataCatchUpTaskExecutor, videoFeedCatchUpTaskExecutor, telegramFeedCatchUpTaskExecutor);
    }

    @Test
    @DisplayName("[기동 시 가격/스코어 갭필, 영상 피드 캐치업, 텔레그램 피드 캐치업을 각각 전용 실행기에 제출한다]")
    void run_submitsEachCatchUpTaskToItsOwnDedicatedExecutor() {
        // given: 실행기가 즉시 동기 실행하는 것처럼 스텁(제출 자체만 검증하면 충분)
        willAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).given(marketDataCatchUpTaskExecutor).execute(any());
        willAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).given(videoFeedCatchUpTaskExecutor).execute(any());
        willAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).given(telegramFeedCatchUpTaskExecutor).execute(any());

        // when
        startupCatchUpRunner.run(null);

        // then
        verify(marketDataRefreshService).refreshAllExclusively();
        verify(stockInvestorTradingRefreshService).refreshIfMissed();
        verify(domesticRegularCloseCaptureScheduler).captureIfWithinStartupSafeWindow();
        verify(overseasPreviousCloseRefreshService).refreshAll();
        verify(feedCollectionFacade).runAllExclusively();
        verify(transcriptCollectionFacade).publishBacklog();
        verify(summaryCollectionFacade).publishBacklog();
        verify(videoRetentionService).runExclusively();
        verify(telegramCollectionFacade).runAllExclusively();
        verify(telegramDigestGenerationFacade).runAllExclusively();
        verify(telegramPostRetentionService).runExclusively();
    }

    @Test
    @DisplayName("[정규장 종가 캡처를 가격/스코어 갭필보다 먼저 실행한다]")
    void run_capturesRegularCloseBeforeMarketDataGapFill() {
        // given: 갭필(refreshAllExclusively)이 오래 걸리는 경우 그 뒤에 캡처를 실행하면
        // 15:30~15:35 안전 시간대를 갭필이 통째로 잡아먹어 넘겨버리는 문제가 있었다
        // (2026-09-21 발견) - 순서가 역전되지 않도록 고정하는 회귀 테스트.
        willAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).given(marketDataCatchUpTaskExecutor).execute(any());

        // when
        startupCatchUpRunner.run(null);

        // then
        var order = inOrder(domesticRegularCloseCaptureScheduler, marketDataRefreshService);
        order.verify(domesticRegularCloseCaptureScheduler).captureIfWithinStartupSafeWindow();
        order.verify(marketDataRefreshService).refreshAllExclusively();
    }

    @Test
    @DisplayName("[해외 전일 종가 선수집은 가격/스코어 갭필보다 먼저 실행한다]")
    void run_refreshesOverseasPreviousCloseBeforeMarketDataGapFill() {
        // given: 갭필은 국내부터 처리해 해외까지 20분 넘게 걸려, 그 뒤면 08:00 전 미국 애프터마켓 등락률이
        // 미확정 전일 종가를 쓴다
        willAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).given(marketDataCatchUpTaskExecutor).execute(any());

        // when
        startupCatchUpRunner.run(null);

        // then
        var order = inOrder(overseasPreviousCloseRefreshService, marketDataRefreshService);
        order.verify(overseasPreviousCloseRefreshService).refreshAll();
        order.verify(marketDataRefreshService).refreshAllExclusively();
    }

    @Test
    @DisplayName("[종목별 투자자 매매동향 캐치업은 가격/스코어 갭필 뒤에 실행한다]")
    void run_catchesUpStockInvestorTradingAfterMarketDataGapFill() {
        // given: 갭필이 거래대금 순위(갱신 순서 기준)를 최신으로 만든 뒤에 돌아야 한다
        willAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).given(marketDataCatchUpTaskExecutor).execute(any());

        // when
        startupCatchUpRunner.run(null);

        // then
        var order = inOrder(marketDataRefreshService, stockInvestorTradingRefreshService);
        order.verify(marketDataRefreshService).refreshAllExclusively();
        order.verify(stockInvestorTradingRefreshService).refreshIfMissed();
    }

    @Test
    @DisplayName("[실행기 제출만 하고 실제로 실행시키지 않으면 캐치업 로직이 호출되지 않는다]")
    void run_withoutExecutorRunningTask_doesNotInvokeCatchUpLogic() {
        // when
        startupCatchUpRunner.run(null);

        // then
        verify(marketDataCatchUpTaskExecutor).execute(any());
        verify(videoFeedCatchUpTaskExecutor).execute(any());
        verify(telegramFeedCatchUpTaskExecutor).execute(any());
        verifyNoInteractions(marketDataRefreshService, stockInvestorTradingRefreshService,
            domesticRegularCloseCaptureScheduler, overseasPreviousCloseRefreshService,
            feedCollectionFacade, transcriptCollectionFacade, summaryCollectionFacade, videoRetentionService,
            telegramCollectionFacade, telegramDigestGenerationFacade, telegramPostRetentionService);
    }
}
