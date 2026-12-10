package com.quantlime.batch.market;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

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
class OhlcvCollectorSchedulerTest {

    @Mock
    private BatchJobLaunchService launchService;

    @Mock
    private MarketRefreshDeferral deferral;

    @InjectMocks
    private OhlcvCollectorScheduler ohlcvCollectorScheduler;

    @Test
    @DisplayName("[매일 15:36 배치는 전종목 갱신 Job을 시작만 한다]")
    void collectDailyOhlcv_launchesMarketRefreshJob() {
        given(launchService.launchMarketRefresh()).willReturn(7L);

        ohlcvCollectorScheduler.collectDailyOhlcv();

        verify(launchService).launchMarketRefresh();
        verifyNoInteractions(deferral);
    }

    @Test
    @DisplayName("[이미 같은 Job이 실행 중(기동 캐치업 등)이라 거부되면 예외 없이 스킵한다]")
    void collectDailyOhlcv_rejected_doesNotThrow() {
        given(launchService.launchMarketRefresh()).willThrow(new BatchLaunchRejectedException(Reason.RUNNING, "이미 실행 중인 배치가 있습니다"));

        assertThatCode(ohlcvCollectorScheduler::collectDailyOhlcv).doesNotThrowAnyException();
        // 그룹 Job이 끝나면 이어서 시작할 수 있도록 거부를 기억한다
        verify(deferral).markRejected();
    }

    @Test
    @DisplayName("[시작 중 예상 밖 예외가 나도 스케줄러 스레드로 전파하지 않는다]")
    void collectDailyOhlcv_unexpectedFailure_doesNotThrow() {
        given(launchService.launchMarketRefresh()).willThrow(new IllegalStateException("boom"));

        assertThatCode(ohlcvCollectorScheduler::collectDailyOhlcv).doesNotThrowAnyException();
        verifyNoInteractions(deferral);
    }
}
