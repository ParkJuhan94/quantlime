package com.quantlime.expertopinion.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.expertopinion.implement.ExpertOpinionFileReader;
import com.quantlime.expertopinion.implement.ExpertOpinionReader;
import com.quantlime.price.cache.DomesticMarketCalendarCache;
import com.quantlime.price.cache.DomesticMarketCalendarCache.BusinessDay;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class ExpertOpinionFreshnessMonitorTest {

    private static final LocalDate WED = LocalDate.of(2026, 12, 23);

    private final ExpertOpinionFileReader fileReader = mock(ExpertOpinionFileReader.class);
    private final ExpertOpinionReader reader = mock(ExpertOpinionReader.class);
    private final DomesticMarketCalendarCache calendar = mock(DomesticMarketCalendarCache.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private ExpertOpinionFreshnessMonitor monitor;

    @BeforeEach
    void setUp() {
        given(fileReader.isConfigured()).willReturn(true);
        monitor = new ExpertOpinionFreshnessMonitor(fileReader, reader, calendar, registry);
    }

    @Test
    @DisplayName("[영업일에 직전 거래일의 의견이 없으면 1, 들어오면 0이 된다]")
    void refresh_tradingDay_followsPreviousBusinessDay() {
        given(calendar.businessDay()).willReturn(Optional.of(new BusinessDay(true, WED)));
        given(reader.existsByDate(WED)).willReturn(false, true);

        monitor.refresh();
        assertThat(overdue()).isEqualTo(1);

        monitor.refresh();
        assertThat(overdue()).isZero();
    }

    @Test
    @DisplayName("[휴장일에는 판단하지 않는다 - 다음 거래일에 알린다]")
    void refresh_holiday_notJudged() {
        given(calendar.businessDay()).willReturn(Optional.of(new BusinessDay(false, WED)));

        monitor.refresh();

        assertThat(overdue()).isNaN();
        verifyNoInteractions(reader);
    }

    @Test
    @DisplayName("[장 캘린더를 못 받거나 직전 거래일을 모르면 이전 값을 유지한다]")
    void refresh_calendarUnknown_keepsPreviousValue() {
        given(calendar.businessDay()).willReturn(Optional.of(new BusinessDay(true, WED)),
            Optional.empty(), Optional.of(new BusinessDay(true, null)));
        given(reader.existsByDate(WED)).willReturn(false);

        monitor.refresh();
        monitor.refresh();
        monitor.refresh();

        assertThat(overdue()).isEqualTo(1);
    }

    @Test
    @DisplayName("[조회가 실패해도 예외를 밖으로 던지지 않고 이전 값을 유지한다]")
    void refresh_readFails_keepsPreviousValue() {
        given(calendar.businessDay()).willReturn(Optional.of(new BusinessDay(true, WED)));
        given(reader.existsByDate(WED)).willReturn(false).willThrow(new IllegalStateException("DB 연결 실패"));

        monitor.refresh();
        monitor.refresh();

        assertThat(overdue()).isEqualTo(1);
    }

    @Test
    @DisplayName("[버킷 설정이 없는 환경에서는 판단하지 않는다]")
    void refresh_notConfigured_notJudged() {
        given(fileReader.isConfigured()).willReturn(false);

        monitor.refresh();

        assertThat(overdue()).isNaN();
        verifyNoInteractions(calendar, reader);
    }

    private double overdue() {
        return registry.get(ExpertOpinionFreshnessMonitor.OVERDUE).gauge().value();
    }
}
