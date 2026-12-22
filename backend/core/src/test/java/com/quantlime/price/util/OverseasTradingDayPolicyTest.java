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
}
