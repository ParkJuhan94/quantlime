package com.quantlime.price.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OverseasTradingDayPolicyTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        // 15:36 배치: 뉴욕은 같은 날 새벽이라 전날까지만 끝났다
        "2026-12-22T15:36:00+09:00, 2026-12-21",
        // 겨울(EST) 정규장 마감은 KST 06:00
        "2026-12-22T05:59:59+09:00, 2026-12-20",
        "2026-12-22T06:00:00+09:00, 2026-12-21",
        // 여름(EDT) 정규장 마감은 KST 05:00
        "2026-07-22T04:59:59+09:00, 2026-07-20",
        "2026-07-22T05:00:00+09:00, 2026-07-21",
    })
    @DisplayName("[뉴욕 16:00이 지나야 그날 일봉을 끝난 것으로 본다]")
    void latestCompletedDate(OffsetDateTime now, LocalDate expected) {
        assertThat(OverseasTradingDayPolicy.latestCompletedDate(now.toInstant())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        // 목요일 아침: 방금 끝난 수요일 정규장
        "2026-12-24T07:40:00+09:00, 2026-12-24T06:00:00+09:00",
        "2026-12-24T05:59:59+09:00, 2026-12-23T06:00:00+09:00",
        // 주말과 월요일 낮은 금요일 정규장(토요일 06:00 KST)이 마지막이다
        "2026-12-27T10:00:00+09:00, 2026-12-26T06:00:00+09:00",
        "2026-12-28T15:36:00+09:00, 2026-12-26T06:00:00+09:00",
        // 여름(EDT)
        "2026-07-22T05:00:00+09:00, 2026-07-22T05:00:00+09:00",
    })
    @DisplayName("[가장 최근 미국 평일의 정규장 마감 시각을 구한다 - 주말은 금요일로 거슬러 간다]")
    void latestWeekdayClose(OffsetDateTime now, OffsetDateTime expected) {
        assertThat(OverseasTradingDayPolicy.latestWeekdayClose(now.toInstant())).isEqualTo(expected.toInstant());
    }
}
