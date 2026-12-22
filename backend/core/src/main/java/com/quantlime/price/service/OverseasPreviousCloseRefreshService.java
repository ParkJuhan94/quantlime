package com.quantlime.price.service;

import com.quantlime.price.cache.PreviousCloseCache;
import com.quantlime.price.implement.DailyPriceReader;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 기동 직후 해외 종목의 최근 일봉을 다시 받아 전일 종가를 확정한다.
 *
 * <p>미국 D일 일봉은 15:36 배치에서 정규장이 열리기 전(데이마켓 도중) 값으로 먼저 저장되고, 다음 평일 배치에서야 정규장 종가로
 * 덮인다. 그 사이 07:40~08:00 미국 애프터마켓의 실시간 등락률은 이 미확정 행을 기준으로 계산돼 틀린다(운영 2026-12-04
 * {@code ANT}: 저장 116.03, 실제 종가 126). 기동 캐치업의 전종목 갱신도 같은 행을 덮어쓰지만 국내 종목을 먼저 처리해
 * 해외까지 20분 넘게 걸리므로, 해외만 따로 먼저 돈다. 전종목 갱신이 이 작업이 끝나길 기다리므로 거래대금 상위
 * {@value #MAX_STOCKS}종목(1~2분)으로 제한한다 - 나머지는 이어지는 전종목 갱신이 같은 행을 확정한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OverseasPreviousCloseRefreshService {

    private static final long TRADING_VALUE_LOOKBACK_MONTHS = 3;
    // 재확정 윈도우(최근 20개 봉)를 그대로 덮어쓰게 하는 최소 요청 일수다.
    private static final int LOOKBACK_DAYS = 1;
    // 서킷이 열렸거나 토큰이 막힌 상황에서 종목 수만큼 실패를 반복하지 않는다. 남은 종목은 이어지는 전종목 갱신이 맡는다.
    private static final int MAX_CONSECUTIVE_FAILURES = 5;
    private static final int MAX_STOCKS = 500;

    private final DailyPriceReader dailyPriceReader;
    private final OverseasDailyPriceBackfillService overseasDailyPriceBackfillService;
    // 필드명으로 PriceCacheConfig의 두 Bean을 구분한다.
    private final PreviousCloseCache overseasPreviousCloseCache;
    private final Clock clock;

    public void refreshAll() {
        LocalDate since = LocalDate.now(clock).minusMonths(TRADING_VALUE_LOOKBACK_MONTHS);
        List<String> stockCodes = dailyPriceReader.findOverseasCodesByTradingValueDesc(since).stream()
            .limit(MAX_STOCKS)
            .toList();
        int refreshed = 0;
        int consecutiveFailures = 0;
        for (String stockCode : stockCodes) {
            try {
                overseasDailyPriceBackfillService.refreshRecent(stockCode, LOOKBACK_DAYS);
                refreshed++;
                consecutiveFailures = 0;
            } catch (Exception e) {
                consecutiveFailures++;
                log.warn("해외 전일 종가 선수집 실패: stockCode={}, error={}", stockCode, e.getMessage());
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    log.warn("해외 전일 종가 선수집 중단(연속 실패 {}회): 처리={}/{}",
                        consecutiveFailures, refreshed, stockCodes.size());
                    break;
                }
            }
        }
        overseasPreviousCloseCache.invalidate();
        log.info("해외 전일 종가 선수집 완료: 대상={}종목, 성공={}종목", stockCodes.size(), refreshed);
    }
}
