package com.quantlime.common.startup;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.telegramfeed.service.TelegramCollectionFacade;
import com.quantlime.telegramfeed.service.TelegramDigestGenerationFacade;
import com.quantlime.telegramfeed.service.TelegramPostRetentionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;

/**
 * 텔레그램 피드 캐치업 제출을 검증한다. 시장 데이터 캐치업(종가 캡처·갭필 등)의 순서 테스트는 2026-12-07 batch 모듈
 * {@code MarketDataStartupCatchUpTest}로 옮겼다.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class StartupCatchUpRunnerTest {

    @Mock
    private TelegramCollectionFacade telegramCollectionFacade;

    @Mock
    private TelegramDigestGenerationFacade telegramDigestGenerationFacade;

    @Mock
    private TelegramPostRetentionService telegramPostRetentionService;

    @Mock
    private TaskExecutor telegramFeedCatchUpTaskExecutor;

    private StartupCatchUpRunner startupCatchUpRunner;

    @BeforeEach
    void setUp() {
        startupCatchUpRunner = new StartupCatchUpRunner(
            telegramCollectionFacade, telegramDigestGenerationFacade, telegramPostRetentionService,
            telegramFeedCatchUpTaskExecutor);
    }

    private static void runImmediately(TaskExecutor executor) {
        willAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).given(executor).execute(any());
    }

    @Test
    @DisplayName("[기동 시 텔레그램 피드 캐치업을 전용 실행기에 제출한다]")
    void run_submitsCatchUpTaskToDedicatedExecutor() {
        // given: 실행기가 즉시 동기 실행하는 것처럼 스텁(제출 자체만 검증하면 충분)
        runImmediately(telegramFeedCatchUpTaskExecutor);

        // when
        startupCatchUpRunner.run(null);

        // then
        verify(telegramCollectionFacade).runAllExclusively();
        verify(telegramDigestGenerationFacade).runAllExclusively();
        verify(telegramPostRetentionService).runExclusively();
    }

    @Test
    @DisplayName("[실행기 제출만 하고 실제로 실행시키지 않으면 캐치업 로직이 호출되지 않는다]")
    void run_withoutExecutorRunningTask_doesNotInvokeCatchUpLogic() {
        // when
        startupCatchUpRunner.run(null);

        // then
        verify(telegramFeedCatchUpTaskExecutor).execute(any());
        verifyNoInteractions(telegramCollectionFacade, telegramDigestGenerationFacade, telegramPostRetentionService);
    }
}
