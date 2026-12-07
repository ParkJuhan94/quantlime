package com.quantlime.price.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.infra.toss.TossApiClient;
import com.quantlime.infra.toss.dto.TossMarketCalendarResponse.MarketSession;
import com.quantlime.infra.toss.dto.TossUsMarketCalendarResponse;
import com.quantlime.infra.toss.dto.TossUsMarketCalendarResponse.UsMarketCalendarResult;
import com.quantlime.infra.toss.dto.TossUsMarketCalendarResponse.UsMarketDay;
import com.quantlime.price.cache.OverseasMarketCalendarCache.RegularSession;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class OverseasMarketCalendarCacheTest {

    @Mock
    private TossApiClient tossApiClient;

    @Spy
    private Clock clock = Clock.systemDefaultZone();

    @InjectMocks
    private OverseasMarketCalendarCache overseasMarketCalendarCache;

    @Test
    @DisplayName("[휴장일(3영업일 전부 regularMarket 없음)이면 개장 중이 아니다]")
    void isMarketOpenNow_allDaysHaveNoRegularMarket_returnsFalse() {
        // given
        UsMarketDay holiday = new UsMarketDay("2026-07-04", null, null, null, null);
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(new UsMarketCalendarResult(holiday, holiday, holiday)));

        // when
        boolean result = overseasMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("[캘린더 응답이 null이면 예외 없이 개장 중이 아닌 것으로 처리한다]")
    void isMarketOpenNow_nullResponse_returnsFalseWithoutThrowing() {
        // given
        given(tossApiClient.getUsMarketCalendar()).willReturn(null);

        // when
        boolean result = overseasMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("[오늘의 정규장 시간대 안이면 개장 중이다]")
    void isMarketOpenNow_todayWithinRegularMarket_returnsTrue() {
        // given: 오늘 정규장을 현재 시각 -1시간 ~ +1시간으로 설정, 나머지 이틀은 세션 없음
        OffsetDateTime now = OffsetDateTime.now();
        UsMarketDay today = dayWithRegularMarket(now.minusHours(1), now.plusHours(1));
        UsMarketDay noSession = new UsMarketDay("x", null, null, null, null);
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(new UsMarketCalendarResult(noSession, today, noSession)));

        // when
        boolean result = overseasMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("[미국 정규장이 자정을 넘겨 전영업일 세션에 걸쳐 있으면 개장 중이다]")
    void isMarketOpenNow_withinPreviousBusinessDayRegularMarketCrossingMidnight_returnsTrue() {
        // given: 실제 KST 22:30~다음날 05:00 패턴을 재현 - "어제" 정규장이
        // 지금(현재 시각)까지 이어지고 있는 상황(예: 새벽 3시). previousBusinessDay만
        // 세션을 주고 today/nextBusinessDay는 세션 없음으로 둔다.
        OffsetDateTime now = OffsetDateTime.now();
        UsMarketDay previousBusinessDay = dayWithRegularMarket(now.minusHours(3), now.plusHours(2));
        UsMarketDay noSession = new UsMarketDay("x", null, null, null, null);
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(
                new UsMarketCalendarResult(previousBusinessDay, noSession, noSession)));

        // when
        boolean result = overseasMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("[정규장 시간대 밖이면 개장 중이 아니다]")
    void isMarketOpenNow_outsideAllRegularMarketSessions_returnsFalse() {
        // given: 3영업일 전부 현재 시각과 무관한(이미 지난) 정규장 시간대
        OffsetDateTime now = OffsetDateTime.now();
        UsMarketDay pastDay = dayWithRegularMarket(now.minusHours(10), now.minusHours(8));
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(new UsMarketCalendarResult(pastDay, pastDay, pastDay)));

        // when
        boolean result = overseasMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("[같은 날 여러 번 호출해도 캘린더 조회는 한 번만 한다]")
    void isMarketOpenNow_calledTwiceSameDay_fetchesCalendarOnlyOnce() {
        // given
        OffsetDateTime now = OffsetDateTime.now();
        UsMarketDay today = dayWithRegularMarket(now.minusHours(1), now.plusHours(1));
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(new UsMarketCalendarResult(today, today, today)));

        // when
        overseasMarketCalendarCache.isMarketOpenNow();
        overseasMarketCalendarCache.isMarketOpenNow();

        // then
        verify(tossApiClient, times(1)).getUsMarketCalendar();
    }

    @Test
    @DisplayName("[캘린더 조회가 예외로 실패하면 예외를 전파하지 않고, 백오프 동안 재호출하지 않는다]")
    void isMarketOpenNow_calendarCallThrows_doesNotRetryEveryTickDuringBackoff() {
        // given
        given(tossApiClient.getUsMarketCalendar())
            .willThrow(new RuntimeException("429 Too Many Requests"));

        // when
        boolean firstCall = overseasMarketCalendarCache.isMarketOpenNow();
        boolean secondCall = overseasMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(firstCall).isFalse();
        assertThat(secondCall).isFalse();
        verify(tossApiClient, times(1)).getUsMarketCalendar();
    }

    @Test
    @DisplayName("[프리마켓 시간대는 정규장 게이트에선 닫힘, 확장 세션 게이트에선 열림이다]")
    void isExtendedSessionOpenNow_withinPreMarket_returnsTrueWhileRegularGateStaysClosed() {
        // given
        OffsetDateTime now = OffsetDateTime.now();
        MarketSession preMarket = new MarketSession(now.minusHours(1).toString(), now.plusHours(1).toString());
        UsMarketDay today = new UsMarketDay("2026-11-06", null, preMarket, null, null);
        UsMarketDay noSession = new UsMarketDay("x", null, null, null, null);
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(new UsMarketCalendarResult(noSession, today, noSession)));

        // when & then
        assertThat(overseasMarketCalendarCache.isExtendedSessionOpenNow()).isTrue();
        assertThat(overseasMarketCalendarCache.isMarketOpenNow()).isFalse();
    }

    @Test
    @DisplayName("[전 영업일 애프터마켓이 이어지는 동안에도 확장 세션은 열림이다]")
    void isExtendedSessionOpenNow_withinPreviousDayAfterMarket_returnsTrue() {
        // given
        OffsetDateTime now = OffsetDateTime.now();
        MarketSession afterMarket = new MarketSession(now.minusHours(1).toString(), now.plusHours(1).toString());
        UsMarketDay previous = new UsMarketDay("2026-11-05", null, null, null, afterMarket);
        UsMarketDay noSession = new UsMarketDay("x", null, null, null, null);
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(new UsMarketCalendarResult(previous, noSession, noSession)));

        // when & then
        assertThat(overseasMarketCalendarCache.isExtendedSessionOpenNow()).isTrue();
    }

    @Test
    @DisplayName("[데이마켓만 열린 시간대는 확장 세션에 포함하지 않는다]")
    void isExtendedSessionOpenNow_onlyDayMarket_returnsFalse() {
        // given
        OffsetDateTime now = OffsetDateTime.now();
        MarketSession dayMarket = new MarketSession(now.minusHours(1).toString(), now.plusHours(1).toString());
        UsMarketDay today = new UsMarketDay("2026-11-06", dayMarket, null, null, null);
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(new UsMarketCalendarResult(today, today, today)));

        // when & then
        assertThat(overseasMarketCalendarCache.isExtendedSessionOpenNow()).isFalse();
    }

    @Test
    @DisplayName("[regularSessions는 정규장이 있는 날만 미국 거래일과 종료 시각으로 준다 - 휴장일은 빠진다]")
    void regularSessions_skipsHolidayAndKeepsTradeDate() {
        // given: 전일(11-25) 정규장, 당일(11-26 추수감사절) 휴장, 익일(11-27) 조기 폐장
        UsMarketDay previous = new UsMarketDay("2026-11-25", null, null,
            new MarketSession("2026-11-25T23:30:00+09:00", "2026-11-26T06:00:00+09:00"), null);
        UsMarketDay holiday = new UsMarketDay("2026-11-26", null, null, null, null);
        UsMarketDay next = new UsMarketDay("2026-11-27", null, null,
            new MarketSession("2026-11-27T23:30:00+09:00", "2026-11-28T03:00:00+09:00"), null);
        given(tossApiClient.getUsMarketCalendar()).willReturn(
            new TossUsMarketCalendarResponse(new UsMarketCalendarResult(previous, holiday, next)));

        // when
        Optional<List<RegularSession>> result = overseasMarketCalendarCache.regularSessions();

        // then
        assertThat(result).hasValueSatisfying(sessions -> assertThat(sessions).containsExactly(
            new RegularSession(LocalDate.of(2026, 11, 25), OffsetDateTime.parse("2026-11-26T06:00:00+09:00")),
            new RegularSession(LocalDate.of(2026, 11, 27), OffsetDateTime.parse("2026-11-28T03:00:00+09:00"))));
    }

    @Test
    @DisplayName("[캘린더 조회가 실패하면 regularSessions는 빈 값이다 - 세션 없음(휴장)과 구분한다]")
    void regularSessions_fetchFailed_returnsEmpty() {
        // given
        given(tossApiClient.getUsMarketCalendar()).willThrow(new IllegalStateException("toss down"));

        // when & then
        assertThat(overseasMarketCalendarCache.regularSessions()).isEmpty();
    }

    private UsMarketDay dayWithRegularMarket(OffsetDateTime start, OffsetDateTime end) {
        MarketSession regularMarket = new MarketSession(start.toString(), end.toString());
        return new UsMarketDay("2026-07-29", null, null, regularMarket, null);
    }
}
