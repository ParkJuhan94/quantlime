package com.quantlime.flowscore.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * 종목의 최신 수급 점수(0~100). 후보 값은 계산 윈도우에 결측이 있으면 null이다. 표시 지표이며 매수 신호가 아니다 -
 * 검증에서 값이 높았던 종목이 이후 시장 대비 덜 오른 경향이 있었다(경고 문구는 프론트가 붙인다).
 */
public record StockFlowScoreResponse(
    @JsonFormat(pattern = "yyyy-MM-dd", timezone = "Asia/Seoul") LocalDate tradeDate,
    @Nullable Double smartMoney,
    @Nullable Double foreign,
    @Nullable Double institution,
    @Nullable Double pensionFund,
    @Nullable Double investmentTrust
) {
}
