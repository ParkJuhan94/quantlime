package com.quantlime.batch.score;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.batch.common.BatchLaunchRejectedException.Reason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class MarketRefreshAfterRebuildTriggerTest {

    @Mock
    private BatchJobLaunchService launchService;

    @InjectMocks
    private MarketRefreshAfterRebuildTrigger trigger;

    @Test
    @DisplayName("[재구성 완료 이벤트를 받으면 전종목 갱신 Job을 시작한다]")
    void launchesMarketRefresh() {
        trigger.onScoreRebuildCompleted(new ScoreRebuildCompletedEvent(11L));

        verify(launchService).launchMarketRefresh();
    }

    @Test
    @DisplayName("[시작이 거부돼도, 그 밖의 오류여도 예외를 밖으로 내보내지 않는다 - 재구성 결과를 바꾸면 안 된다]")
    void launchFailures_areSwallowed() {
        given(launchService.launchMarketRefresh())
            .willThrow(new BatchLaunchRejectedException(Reason.RUNNING, "이미 실행 중"))
            .willThrow(new IllegalStateException("db down"));

        trigger.onScoreRebuildCompleted(new ScoreRebuildCompletedEvent(11L));
        trigger.onScoreRebuildCompleted(new ScoreRebuildCompletedEvent(11L));

        verify(launchService, times(2)).launchMarketRefresh();
    }
}
