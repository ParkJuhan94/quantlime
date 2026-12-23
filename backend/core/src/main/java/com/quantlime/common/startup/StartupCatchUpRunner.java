package com.quantlime.common.startup;

import com.quantlime.common.util.SafeExecutor;
import com.quantlime.telegramfeed.service.TelegramCollectionFacade;
import com.quantlime.telegramfeed.service.TelegramDigestGenerationFacade;
import com.quantlime.telegramfeed.service.TelegramPostRetentionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

/**
 * 서버가 꺼져 있던 시각의 텔레그램 수집·요약·정리를 기동할 때 보완한다. 운영은 밤에 꺼지고 로컬은 필요할 때만 띄워,
 * 그 사이의 정기 스케줄은 그냥 건너뛰어진다. 각 단계는 Redis 락과 상태 기준 후보 선정으로 여러 번 불러도 안전하다.
 *
 * <p>시장 데이터 캐치업은 batch 모듈의 {@code MarketDataStartupCatchUp}이 맡는다(갭필이 Spring Batch Job이라 core가
 * 의존할 수 없다).
 *
 * <p>채널 시딩({@code TelegramChannelSeedInitializer})과의 순서는 보장하지 않는다. 시딩보다 먼저 돌면 이번에는 채널이
 * 없어 아무 일도 하지 않고, 다음 정기 스케줄에서 처리된다.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class StartupCatchUpRunner implements ApplicationRunner {

    private final TelegramCollectionFacade telegramCollectionFacade;
    private final TelegramDigestGenerationFacade telegramDigestGenerationFacade;
    private final TelegramPostRetentionService telegramPostRetentionService;
    private final TaskExecutor telegramFeedCatchUpTaskExecutor;

    @Override
    public void run(ApplicationArguments args) {
        log.info("기동 시 텔레그램 피드 캐치업을 비동기로 트리거합니다");
        telegramFeedCatchUpTaskExecutor.execute(() ->
            SafeExecutor.runSafely("기동 시 텔레그램 피드 캐치업", this::catchUpTelegramFeed));
    }

    // 수집한 글이 있어야 다이제스트를 만들 수 있어 순서대로 부른다.
    private void catchUpTelegramFeed() {
        telegramCollectionFacade.runAllExclusively();
        telegramDigestGenerationFacade.runAllExclusively();
        telegramPostRetentionService.runExclusively();
    }
}
