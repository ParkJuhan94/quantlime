package com.quantlime.price.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.quantlime.price.cache.PreviousCloseCache;
import com.quantlime.price.implement.DailyPriceReader;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class OverseasPreviousCloseRefreshServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T22:40:00Z"), ZoneId.of("Asia/Seoul"));

    @Mock
    private DailyPriceReader dailyPriceReader;

    @Mock
    private OverseasDailyPriceBackfillService overseasDailyPriceBackfillService;

    @Mock
    private PreviousCloseCache overseasPreviousCloseCache;

    private OverseasPreviousCloseRefreshService service;

    @BeforeEach
    void setUp() {
        service = new OverseasPreviousCloseRefreshService(
            dailyPriceReader, overseasDailyPriceBackfillService, overseasPreviousCloseCache, CLOCK);
    }

    @Test
    @DisplayName("[거래대금 순서대로 최근 일봉을 다시 받은 뒤 전일 종가 캐시를 비운다]")
    void refreshAll_refreshesInTradingValueOrderThenInvalidatesCache() {
        // given
        given(dailyPriceReader.findOverseasCodesByTradingValueDesc(LocalDate.of(2026, 9, 8)))
            .willReturn(List.of("NVDA", "AAPL"));

        // when
        service.refreshAll();

        // then
        var order = inOrder(overseasDailyPriceBackfillService, overseasPreviousCloseCache);
        order.verify(overseasDailyPriceBackfillService).refreshRecent(eq("NVDA"), anyInt());
        order.verify(overseasDailyPriceBackfillService).refreshRecent(eq("AAPL"), anyInt());
        order.verify(overseasPreviousCloseCache).invalidate();
    }

    @Test
    @DisplayName("[거래대금 상위 500종목까지만 받고 나머지는 전종목 갱신에 맡긴다]")
    void refreshAll_limitsToTopTradingValue() {
        // given
        List<String> codes = IntStream.rangeClosed(1, 501).mapToObj(i -> "S" + i).toList();
        given(dailyPriceReader.findOverseasCodesByTradingValueDesc(any())).willReturn(codes);

        // when
        service.refreshAll();

        // then
        verify(overseasDailyPriceBackfillService, times(500)).refreshRecent(anyString(), anyInt());
        verify(overseasDailyPriceBackfillService, never()).refreshRecent(eq("S501"), anyInt());
    }

    @Test
    @DisplayName("[한 종목이 실패해도 나머지 종목은 계속 받는다]")
    void refreshAll_singleFailure_continues() {
        // given
        given(dailyPriceReader.findOverseasCodesByTradingValueDesc(any())).willReturn(List.of("BAD", "AAPL"));
        willThrow(new IllegalStateException("캔들 조회 실패"))
            .given(overseasDailyPriceBackfillService).refreshRecent(eq("BAD"), anyInt());

        // when
        service.refreshAll();

        // then
        verify(overseasDailyPriceBackfillService).refreshRecent(eq("AAPL"), anyInt());
        verify(overseasPreviousCloseCache).invalidate();
    }

    @Test
    @DisplayName("[연속 5번 실패하면 남은 종목은 건너뛰고 캐시는 비운다]")
    void refreshAll_consecutiveFailures_stopsEarly() {
        // given: 서킷이 열린 상황 - 남은 종목은 이어지는 전종목 갱신이 맡는다
        given(dailyPriceReader.findOverseasCodesByTradingValueDesc(any()))
            .willReturn(List.of("A", "B", "C", "D", "E", "F", "G"));
        willThrow(new IllegalStateException("CircuitBreaker 'toss' is OPEN"))
            .given(overseasDailyPriceBackfillService).refreshRecent(anyString(), anyInt());

        // when
        service.refreshAll();

        // then
        verify(overseasDailyPriceBackfillService, times(5)).refreshRecent(anyString(), anyInt());
        verify(overseasDailyPriceBackfillService, never()).refreshRecent(eq("F"), anyInt());
        verify(overseasPreviousCloseCache).invalidate();
    }
}
