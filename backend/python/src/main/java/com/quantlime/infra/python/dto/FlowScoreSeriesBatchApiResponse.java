package com.quantlime.infra.python.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 종목별 날짜별 수급 점수 시계열 응답(/calculate/flow-score/series). 워밍업(79거래일) 미만이거나 윈도우 안에 결측이
 * 있는 날은 후보 값이 전부 또는 일부 null이다.
 */
public record FlowScoreSeriesBatchApiResponse(
    List<StockFlowScoreSeriesApiResponse> scores
) {

    public record StockFlowScoreSeriesApiResponse(
        @JsonProperty("stock_code") String stockCode,
        @JsonProperty("daily_scores") List<DailyFlowScoreApiResponse> dailyScores
    ) {
    }

    public record DailyFlowScoreApiResponse(
        String date,
        @JsonProperty("smart_money") @Nullable Double smartMoney,
        @Nullable Double foreign,
        @Nullable Double institution,
        @JsonProperty("pension_fund") @Nullable Double pensionFund,
        @JsonProperty("investment_trust") @Nullable Double investmentTrust
    ) {
    }
}
