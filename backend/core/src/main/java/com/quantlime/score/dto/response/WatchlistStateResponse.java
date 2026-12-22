package com.quantlime.score.dto.response;

import org.jspecify.annotations.Nullable;

/**
 * 홈 "내 관심종목" 카드 한 칸. 최신 스코어의 사분면과 그 직전 산출일의 사분면을 함께 준다(직전 거래일 대비 상태 변화).
 * 아직 스코어가 없는 종목은 점수·사분면이 모두 null이고, 이전 이력이 없거나 최신 스코어가
 * 오래돼(거래정지 등) 비교하지 않는 종목은 previousQuadrant만 null이다.
 */
public record WatchlistStateResponse(
    String stockCode,
    String stockName,
    @Nullable Double trendScore,
    @Nullable Double meanReversionScore,
    @Nullable String quadrant,
    @Nullable String previousQuadrant
) {
}
