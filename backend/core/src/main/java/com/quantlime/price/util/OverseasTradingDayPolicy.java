package com.quantlime.price.util;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * 해외(미국) 일봉이 정규장까지 끝난 날짜인지 가르는 규칙.
 *
 * <p>Toss는 정규장이 열리기 전 데이마켓(KST 낮)부터 그날 일봉을 내려준다. 15:36 KST 배치가 저장한 그날 봉은 거래량이
 * 평소의 1% 수준이고 절반 넘는 종목은 0이다(2026-12-22 운영 실측). 이 봉으로 스코어를 계산하면 안 되므로 계산 입력을
 * 마지막으로 끝난 정규장까지로 자른다. 휴장일은 봉 자체가 없어 따로 거를 필요가 없고, 캘린더 API에 기대지 않아 조회
 * 실패가 스코어 계산을 막지 않는다. 조기 폐장일(13:00)도 16:00까지 기다린다.
 */
public final class OverseasTradingDayPolicy {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalTime REGULAR_CLOSE = LocalTime.of(16, 0);

    private OverseasTradingDayPolicy() {
    }

    /** 이 날짜까지의 일봉은 정규장이 끝났다 - 뉴욕 16:00이 지났으면 뉴욕의 오늘, 아니면 어제. */
    public static LocalDate latestCompletedDate(Instant now) {
        ZonedDateTime newYork = now.atZone(NEW_YORK);
        LocalDate today = newYork.toLocalDate();
        return newYork.toLocalTime().isBefore(REGULAR_CLOSE) ? today.minusDays(1) : today;
    }

    /**
     * 가장 최근 미국 평일의 정규장 마감 시각(뉴욕 16:00). 미국 휴장일도 평일이면 마감으로 센다 - 새 일봉이 없는 날 갱신이 한 번
     * 더 도는 쪽이, 캘린더 조회 실패로 갱신을 빠뜨리는 쪽보다 안전하다.
     */
    public static Instant latestWeekdayClose(Instant now) {
        LocalDate date = latestCompletedDate(now);
        while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.minusDays(1);
        }
        return date.atTime(REGULAR_CLOSE).atZone(NEW_YORK).toInstant();
    }
}
