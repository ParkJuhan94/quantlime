package com.quantlime.price.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.infra.toss.TossApiClient;
import com.quantlime.infra.toss.dto.TossMarketCalendarResponse;
import com.quantlime.infra.toss.dto.TossMarketCalendarResponse.KrMarketCalendarResult;
import com.quantlime.infra.toss.dto.TossMarketCalendarResponse.MarketDay;
import com.quantlime.infra.toss.dto.TossMarketCalendarResponse.MarketSession;
import com.quantlime.infra.toss.dto.TossMarketCalendarResponse.MarketSessions;
import com.quantlime.price.cache.DomesticMarketCalendarCache.BusinessDay;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
class DomesticMarketCalendarCacheTest {

    @Mock
    private TossApiClient tossApiClient;

    @Spy
    private Clock clock = Clock.systemDefaultZone();

    @InjectMocks
    private DomesticMarketCalendarCache domesticMarketCalendarCache;

    @Test
    @DisplayName("[휴장일이면 개장 중이 아니다]")
    void isMarketOpenNow_holiday_returnsFalse() {
        // given: today.integrated가 null인 휴장일 응답
        given(tossApiClient.getMarketCalendar()).willReturn(
            new TossMarketCalendarResponse(
                new KrMarketCalendarResult(new MarketDay("2026-05-05", null), null)));

        // when
        boolean result = domesticMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("[캘린더 응답이 null이면 예외 없이 개장 중이 아닌 것으로 처리한다]")
    void isMarketOpenNow_nullResponse_returnsFalseWithoutThrowing() {
        // given
        given(tossApiClient.getMarketCalendar()).willReturn(null);

        // when
        boolean result = domesticMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("[영업일이고 현재 시각이 정규장 시간대 안이면 개장 중이다]")
    void isMarketOpenNow_businessDayWithinHours_returnsTrue() {
        // given: 정규장 시간을 현재 시각 -1시간 ~ +1시간으로 설정
        given(tossApiClient.getMarketCalendar()).willReturn(businessDayResponse(-1, 1));

        // when
        boolean result = domesticMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("[영업일이어도 현재 시각이 정규장 시간대 밖이면 개장 중이 아니다]")
    void isMarketOpenNow_businessDayOutsideHours_returnsFalse() {
        // given: 정규장 시간을 현재 시각 이전(-2시간 ~ -1시간)으로 설정
        given(tossApiClient.getMarketCalendar()).willReturn(businessDayResponse(-2, -1));

        // when
        boolean result = domesticMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("[같은 날 여러 번 호출해도 캘린더 조회는 한 번만 한다]")
    void isMarketOpenNow_calledTwiceSameDay_fetchesCalendarOnlyOnce() {
        // given
        given(tossApiClient.getMarketCalendar()).willReturn(businessDayResponse(-1, 1));

        // when
        domesticMarketCalendarCache.isMarketOpenNow();
        domesticMarketCalendarCache.isMarketOpenNow();

        // then
        verify(tossApiClient, times(1)).getMarketCalendar();
    }

    @Test
    @DisplayName("[캘린더 조회가 예외로 실패하면 예외를 전파하지 않고, 백오프 동안 재호출하지 않는다]")
    void isMarketOpenNow_calendarCallThrows_doesNotRetryEveryTickDuringBackoff() {
        // given
        given(tossApiClient.getMarketCalendar())
            .willThrow(new RuntimeException("429 Too Many Requests"));

        // when: 스케줄러 틱을 흉내내 짧은 간격으로 반복 호출
        boolean firstCall = domesticMarketCalendarCache.isMarketOpenNow();
        boolean secondCall = domesticMarketCalendarCache.isMarketOpenNow();
        boolean thirdCall = domesticMarketCalendarCache.isMarketOpenNow();

        // then: 예외 없이 안전하게 false 처리되고, 백오프 중이라 최초 1회만 호출됨
        assertThat(firstCall).isFalse();
        assertThat(secondCall).isFalse();
        assertThat(thirdCall).isFalse();
        verify(tossApiClient, times(1)).getMarketCalendar();
    }

    @Test
    @DisplayName("[정규장 시간 밖이어도 NXT 프리마켓 시간대 안이면 개장 중이다]")
    void isMarketOpenNow_withinPreMarketOnly_returnsTrue() {
        // given: 정규장은 현재 시각 이후(+2~+3시간)로 아직 시작 전, 프리마켓만 현재 시각을 포함
        OffsetDateTime now = OffsetDateTime.now();
        MarketSession preMarket = session(now.minusHours(1), now.plusHours(1));
        MarketSession regularMarket = session(now.plusHours(2), now.plusHours(3));
        MarketDay today = new MarketDay(
            now.toLocalDate().toString(),
            new MarketSessions(preMarket, regularMarket, null));
        given(tossApiClient.getMarketCalendar()).willReturn(
            new TossMarketCalendarResponse(new KrMarketCalendarResult(today, null)));

        // when
        boolean result = domesticMarketCalendarCache.isMarketOpenNow();

        // then
        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("[휴장일이면 영업일이 아니다]")
    void isTradingDayToday_holiday_returnsFalse() {
        // given: today.integrated가 null인 휴장일 응답
        given(tossApiClient.getMarketCalendar()).willReturn(
            new TossMarketCalendarResponse(
                new KrMarketCalendarResult(new MarketDay("2026-05-05", null), null)));

        // when
        boolean result = domesticMarketCalendarCache.isTradingDayToday();

        // then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("[영업일이면 정규장 시간 밖(장마감 후)이어도 영업일이다]")
    void isTradingDayToday_businessDayAfterClose_returnsTrue() {
        // given: 정규장 시간을 현재 시각 이전(-2시간 ~ -1시간, 이미 마감)으로 설정
        given(tossApiClient.getMarketCalendar()).willReturn(businessDayResponse(-2, -1));

        // when
        boolean result = domesticMarketCalendarCache.isTradingDayToday();

        // then
        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("[isMarketOpenNow와 isTradingDayToday를 같은 날 함께 호출해도 캘린더 조회는 한 번만 한다]")
    void isTradingDayToday_calledAfterIsMarketOpenNow_reusesSameDayCache() {
        // given
        given(tossApiClient.getMarketCalendar()).willReturn(businessDayResponse(-1, 1));

        // when
        domesticMarketCalendarCache.isMarketOpenNow();
        domesticMarketCalendarCache.isTradingDayToday();

        // then
        verify(tossApiClient, times(1)).getMarketCalendar();
    }

    @Test
    @DisplayName("[businessDay는 영업 여부와 응답의 직전 영업일을 함께 준다 - 스코어 신선도 감시의 국내 기대일 근거]")
    void businessDay_returnsTradingDayAndPreviousBusinessDay() {
        // given: 휴장일 응답이지만 직전 영업일은 내려온다
        given(tossApiClient.getMarketCalendar()).willReturn(
            new TossMarketCalendarResponse(new KrMarketCalendarResult(
                new MarketDay("2026-05-05", null), new MarketDay("2026-05-04", null))));

        // when
        Optional<BusinessDay> result = domesticMarketCalendarCache.businessDay();

        // then
        assertThat(result).contains(new BusinessDay(false, LocalDate.of(2026, 5, 4)));
    }

    @Test
    @DisplayName("[캘린더 조회가 실패하면 businessDay는 빈 값이다 - 휴장으로 치면 그날 감시가 꺼지기 때문]")
    void businessDay_fetchFailed_returnsEmpty() {
        // given
        given(tossApiClient.getMarketCalendar()).willThrow(new IllegalStateException("toss down"));

        // when
        Optional<BusinessDay> result = domesticMarketCalendarCache.businessDay();

        // then: isTradingDayToday()는 같은 상황에서 false(휴장)다
        assertThat(result).isEmpty();
        assertThat(domesticMarketCalendarCache.isTradingDayToday()).isFalse();
    }

    @Test
    @DisplayName("[캘린더 응답이 비어 있으면 businessDay는 빈 값이다]")
    void businessDay_emptyResponse_returnsEmpty() {
        // given
        given(tossApiClient.getMarketCalendar()).willReturn(null);

        // when & then
        assertThat(domesticMarketCalendarCache.businessDay()).isEmpty();
    }

    private TossMarketCalendarResponse businessDayResponse(long startOffsetHours, long endOffsetHours) {
        OffsetDateTime start = OffsetDateTime.now().plusHours(startOffsetHours);
        OffsetDateTime end = OffsetDateTime.now().plusHours(endOffsetHours);
        MarketSession regularMarket = new MarketSession(start.toString(), end.toString());
        MarketDay today = new MarketDay(
            OffsetDateTime.now().toLocalDate().toString(),
            new MarketSessions(null, regularMarket, null));
        return new TossMarketCalendarResponse(new KrMarketCalendarResult(today, null));
    }

    private MarketSession session(OffsetDateTime start, OffsetDateTime end) {
        return new MarketSession(start.toString(), end.toString());
    }
}
