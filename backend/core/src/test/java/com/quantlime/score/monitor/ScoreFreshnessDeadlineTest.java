package com.quantlime.score.monitor;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.common.config.ClockConfig;
import com.quantlime.price.cache.DomesticMarketCalendarCache.BusinessDay;
import com.quantlime.price.cache.OverseasMarketCalendarCache.RegularSession;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class ScoreFreshnessDeadlineTest {

    // 2026-12-03(목)~12-08(화). 미국 정규장은 KST 23:30~다음 날 06:00(겨울).
    private static final RegularSession THU = session("2026-12-03", "2026-12-04T06:00:00+09:00");
    private static final RegularSession FRI = session("2026-12-04", "2026-12-05T06:00:00+09:00");
    private static final RegularSession MON = session("2026-12-07", "2026-12-08T06:00:00+09:00");
    private static final RegularSession TUE = session("2026-12-08", "2026-12-09T06:00:00+09:00");

    @Test
    @DisplayName("[국내: 영업일 18:30이 지나면 오늘 스코어를 기대한다]")
    void expectedDomestic_tradingDayAfterDeadline_today() {
        LocalDate result = ScoreFreshnessDeadline.expectedDomestic(
            kst("2026-12-07T18:30"), Optional.of(new BusinessDay(true, LocalDate.of(2026, 12, 4))));

        assertThat(result).isEqualTo(LocalDate.of(2026, 12, 7));
    }

    @Test
    @DisplayName("[국내: 영업일이라도 18:30 전이면 직전 영업일까지만 기대한다 - 15:36 배치가 도는 중일 수 있다]")
    void expectedDomestic_tradingDayBeforeDeadline_previousBusinessDay() {
        LocalDate result = ScoreFreshnessDeadline.expectedDomestic(
            kst("2026-12-07T18:29"), Optional.of(new BusinessDay(true, LocalDate.of(2026, 12, 4))));

        assertThat(result).isEqualTo(LocalDate.of(2026, 12, 4));
    }

    @Test
    @DisplayName("[국내: 휴장일 밤에는 캘린더의 직전 영업일을 기대한다 - 그날 스코어가 없는 건 정상]")
    void expectedDomestic_holiday_previousBusinessDay() {
        // given: 2026-10-05(월) 추석 연휴, 직전 영업일은 10-02(금)
        LocalDate result = ScoreFreshnessDeadline.expectedDomestic(
            kst("2026-10-05T20:00"), Optional.of(new BusinessDay(false, LocalDate.of(2026, 10, 2))));

        assertThat(result).isEqualTo(LocalDate.of(2026, 10, 2));
    }

    @Test
    @DisplayName("[국내: 캘린더를 못 받으면 평일을 영업일로 보고 직전 평일을 쓴다]")
    void expectedDomestic_calendarUnknown_fallsBackToWeekdays() {
        assertThat(ScoreFreshnessDeadline.expectedDomestic(kst("2026-12-07T10:00"), Optional.empty()))
            .isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(ScoreFreshnessDeadline.expectedDomestic(kst("2026-12-07T19:00"), Optional.empty()))
            .isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(ScoreFreshnessDeadline.expectedDomestic(kst("2026-12-05T20:00"), Optional.empty()))
            .isEqualTo(LocalDate.of(2026, 12, 4));
    }

    @Test
    @DisplayName("[국내: 응답에 직전 영업일이 없으면 직전 평일로 대신한다]")
    void expectedDomestic_previousBusinessDayMissing_fallsBackToPreviousWeekday() {
        LocalDate result = ScoreFreshnessDeadline.expectedDomestic(
            kst("2026-12-07T10:00"), Optional.of(new BusinessDay(true, null)));

        assertThat(result).isEqualTo(LocalDate.of(2026, 12, 4));
    }

    @Test
    @DisplayName("[해외: 금요일 18:30 뒤엔 목요일 미국 거래일을 기대한다 - 금요일 세션은 월요일 배치 몫이다]")
    void expectedOverseas_fridayEvening_thursdayTradeDate() {
        Optional<LocalDate> result = ScoreFreshnessDeadline.expectedOverseas(
            kst("2026-12-04T19:00"), List.of(THU, FRI, MON));

        assertThat(result).contains(LocalDate.of(2026, 12, 3));
    }

    @Test
    @DisplayName("[해외: 월요일 18:30 전엔 필요한 목요일 세션이 3영업일 창 밖이라 판단을 보류한다]")
    void expectedOverseas_mondayBeforeDeadline_unknown() {
        Optional<LocalDate> result = ScoreFreshnessDeadline.expectedOverseas(
            kst("2026-12-07T10:00"), List.of(FRI, MON, TUE));

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("[해외: 월요일 18:30 뒤엔 금요일 미국 거래일을 기대한다]")
    void expectedOverseas_mondayEvening_fridayTradeDate() {
        Optional<LocalDate> result = ScoreFreshnessDeadline.expectedOverseas(
            kst("2026-12-07T19:00"), List.of(FRI, MON, TUE));

        assertThat(result).contains(LocalDate.of(2026, 12, 4));
    }

    @Test
    @DisplayName("[해외: 미국 휴장 다음 날은 기대일이 움직이지 않는다 - 추수감사절(11-26) 다음 날 오탐 방지]")
    void expectedOverseas_usHoliday_doesNotAdvance() {
        // given: 11-25(수) 정규장, 11-26(목) 휴장(세션 없음), 11-27(금) 조기 폐장
        RegularSession wednesday = session("2026-11-25", "2026-11-26T06:00:00+09:00");
        RegularSession friday = session("2026-11-27", "2026-11-28T03:00:00+09:00");

        // when: 11-27(금) 19:00 KST - 목요일 세션이 없으니 여전히 11-25까지만 기대한다
        Optional<LocalDate> result = ScoreFreshnessDeadline.expectedOverseas(
            kst("2026-11-27T19:00"), List.of(wednesday, friday));

        // then
        assertThat(result).contains(LocalDate.of(2026, 11, 25));
    }

    @Test
    @DisplayName("[해외: 캘린더 세션이 비어 있으면 판단을 보류한다]")
    void expectedOverseas_noSessions_unknown() {
        assertThat(ScoreFreshnessDeadline.expectedOverseas(kst("2026-12-07T19:00"), List.of())).isEmpty();
    }

    private static ZonedDateTime kst(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(ClockConfig.KST);
    }

    private static RegularSession session(String tradeDate, String endTime) {
        return new RegularSession(LocalDate.parse(tradeDate), OffsetDateTime.parse(endTime));
    }
}
