package com.quantlime.batch.market;

import java.time.Clock;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * 오늘 15:36 정기 갱신이 배제 그룹 때문에 거부됐는지 기억한다. 긴 복구 Job이 도는 동안 15:36이 지나면 그날 갱신이 조용히
 * 빠지므로({@link OhlcvCollectorScheduler}), 그 Job이 끝났을 때 이어서 갱신을 시작해야 하는지 판단하는 근거다
 * ({@link MarketRefreshAfterPriceJobTrigger}).
 *
 * <p>메모리에만 둔다 - 서버가 재기동되면 도는 Job은 FAILED로 정리되고 기동 캐치업이 갱신을 따로 시작하니 잃어도 안전하다.
 */
@Component
@RequiredArgsConstructor
public class MarketRefreshDeferral {

    private final Clock clock;

    @Nullable
    private volatile LocalDate rejectedOn;

    public void markRejected() {
        rejectedOn = LocalDate.now(clock);
    }

    public boolean isPendingToday() {
        return LocalDate.now(clock).equals(rejectedOn);
    }

    public void clear() {
        rejectedOn = null;
    }
}
