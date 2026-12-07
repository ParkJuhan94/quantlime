package com.quantlime.score.monitor;

import com.quantlime.price.cache.DomesticMarketCalendarCache.BusinessDay;
import com.quantlime.price.cache.OverseasMarketCalendarCache.RegularSession;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * "지금쯤 이미 반영됐어야 하는 최신 스코어 기준일"을 정한다(2026-12-07, 스코어 조용한 정지 감시).
 *
 * <p>전종목 갱신은 평일 15:36 KST에 돌고(batch 모듈 {@code OhlcvCollectorScheduler}가 {@code marketRefreshJob}을 시작) fan-in 대기 상한이 100분이라, 그날 스코어는
 * 늦어도 {@link #DEADLINE}(18:30)까지는 채워져 있어야 한다. 스코어일({@code score_date})은 배치일이 아니라 엔진이
 * 돌려준 시세 거래일이다 - 국내는 KRX 거래일, 해외는 미국 거래일(2026-12-07 로컬 DB 실측: 11-26 KST 밤 실행이 해외
 * 11-24·11-25를, 11-28 실행이 11-27을 썼다).
 *
 * <ul>
 *   <li>국내: 오늘이 영업일이고 18:30이 지났으면 오늘, 아니면 직전 영업일. 휴장일·주말에도 직전 영업일을 기대하므로
 *       정지가 이어지는 동안 알림이 자정마다 풀리지 않는다.
 *   <li>해외: 끝난 미국 정규장 중, 그 세션을 처음 반영하는 평일 배치(세션 종료 KST 날짜 이후 첫 평일)의 18:30이 이미
 *       지난 가장 최근 세션의 미국 거래일. 미국 휴장일은 세션이 없어 기대일이 움직이지 않으므로 오탐이 없다. Toss 응답은
 *       전일·당일·익일 3영업일뿐이라 조건을 만족하는 세션이 창 밖이면(월요일 18:30 전 등) 판단을 보류한다(빈 값).
 * </ul>
 */
final class ScoreFreshnessDeadline {

    static final LocalTime DEADLINE = LocalTime.of(18, 30);

    private ScoreFreshnessDeadline() {
    }

    /**
     * @param businessDay 오늘 캘린더를 못 받았으면 빈 값 - 평일을 영업일로 보고 직전 평일을 직전 영업일로 쓴다
     *     (공휴일 다음 날 오탐 가능성은 캘린더 조회가 실패한 날에만 남는다).
     */
    static LocalDate expectedDomestic(ZonedDateTime now, Optional<BusinessDay> businessDay) {
        LocalDate today = now.toLocalDate();
        boolean tradingDay = businessDay.map(BusinessDay::tradingDay).orElse(isWeekday(today));
        if (tradingDay && !now.toLocalTime().isBefore(DEADLINE)) {
            return today;
        }
        return businessDay.map(BusinessDay::previousBusinessDay)
            .orElseGet(() -> previousWeekday(today));
    }

    static Optional<LocalDate> expectedOverseas(ZonedDateTime now, List<RegularSession> sessions) {
        ZoneId zone = now.getZone();
        return sessions.stream()
            .filter(session -> !now.isBefore(deadlineOf(session, zone)))
            .max(Comparator.comparing(RegularSession::tradeDate))
            .map(RegularSession::tradeDate);
    }

    /** 세션이 끝난 KST 날짜 이후 첫 평일 배치(15:36 cron은 MON-FRI)의 마감 시각. */
    private static ZonedDateTime deadlineOf(RegularSession session, ZoneId zone) {
        LocalDate sessionEndDate = session.endTime().atZoneSameInstant(zone).toLocalDate();
        return nextWeekdayOnOrAfter(sessionEndDate).atTime(DEADLINE).atZone(zone);
    }

    private static boolean isWeekday(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY;
    }

    private static LocalDate previousWeekday(LocalDate date) {
        LocalDate candidate = date.minusDays(1);
        while (!isWeekday(candidate)) {
            candidate = candidate.minusDays(1);
        }
        return candidate;
    }

    private static LocalDate nextWeekdayOnOrAfter(LocalDate date) {
        LocalDate candidate = date;
        while (!isWeekday(candidate)) {
            candidate = candidate.plusDays(1);
        }
        return candidate;
    }
}
