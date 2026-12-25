package com.quantlime.batch.market;

import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.price.util.OverseasTradingDayPolicy;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.stereotype.Component;

/**
 * 지금 전종목 갱신이 한 번 더 필요한지 정한다(2026-12-24). 기동 캐치업이 배포할 때마다 무조건 돌아 20~58분씩 다음 배포를 막았는데,
 * 새로 마감된 장이 없으면 다시 돌아도 바뀌는 데이터가 거의 없다.
 *
 * <p>갱신이 필요해지는 시각은 하루 두 번이다.
 * <ul>
 *   <li>평일 15:36: 국내 당일 점수.
 *   <li>미국 평일 정규장 마감(겨울 06:00, 여름 05:00 KST): 미국 당일 점수. 국내 전날 일봉의 20:00 확정값도 이 실행이 받는다 -
 *       그래서 미국장이 쉬는 날에도 건너뛰지 않는다.
 * </ul>
 *
 * <p>둘 중 더 최근 시각 이후에 <b>시작해</b> COMPLETED로 끝난 갱신이 있으면 이번 몫은 끝났다. 점수일이 아니라 실행 이력을 보는
 * 이유는, 절반만 돌고 끊긴 배치도 최신 점수일은 이미 새 날짜라 완료로 보이고, 국내 일봉 확정 여부는 점수일에 나타나지 않기 때문이다.
 * 완료된 갱신에서 실패한 일부 종목은 다음 몫이 채운다.
 */
@Component
@RequiredArgsConstructor
public class MarketRefreshDuePolicy {

    private static final int RECENT_EXECUTION_LIMIT = 50;

    private final BatchJobLaunchService launchService;
    private final Clock clock;

    public boolean isDue() {
        LocalDateTime dueSince = latestDueTime();
        return launchService.recentExecutions(RECENT_EXECUTION_LIMIT).stream()
            .filter(view -> MarketRefreshJobConfig.JOB_NAME.equals(view.jobName()))
            .filter(view -> BatchStatus.COMPLETED.name().equals(view.status()))
            .map(BatchExecutionView::startTime)
            .noneMatch(startTime -> startTime != null && !startTime.isBefore(dueSince));
    }

    /** 갱신이 마지막으로 필요해진 시각. */
    LocalDateTime latestDueTime() {
        LocalDateTime domestic = latestRegularRefreshTime(LocalDateTime.now(clock));
        LocalDateTime overseas = LocalDateTime.ofInstant(
            OverseasTradingDayPolicy.latestWeekdayClose(clock.instant()), clock.getZone());
        return domestic.isAfter(overseas) ? domestic : overseas;
    }

    private static LocalDateTime latestRegularRefreshTime(LocalDateTime now) {
        LocalDate date = now.toLocalDate();
        if (now.toLocalTime().isBefore(OhlcvCollectorScheduler.REGULAR_REFRESH_TIME)) {
            date = date.minusDays(1);
        }
        while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.minusDays(1);
        }
        return date.atTime(OhlcvCollectorScheduler.REGULAR_REFRESH_TIME);
    }
}
