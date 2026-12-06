package com.quantlime.tradingflow.event;

import java.time.LocalDate;

/**
 * 전 종목 투자자 매매동향 갱신이 중단 없이 끝났음을 알리는 순수 도메인 이벤트. {@code tradeDate}는 이 시점에 저장된 가장
 * 최근 거래일이다. 수급 점수 계산(batch 모듈)이 구독한다 - tradingflow가 후속 작업의 구현을 직접 알지 않게 하려는 분리다.
 */
public record StockInvestorTradingRefreshedEvent(LocalDate tradeDate) {
}
