package com.quantlime.infra.python.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 종목별 일 수급 행(/calculate/flow-score/series 요청). 순매수·거래량은 잠정 행 등으로 비어 있을 수 있어 전부
 * nullable이고, 날짜가 String인 이유는 다른 python DTO와 같다({@link ScoreBatchApiRequest} 주석 참고).
 */
public record FlowScoreBatchApiRequest(
    List<StockFlowApiRequest> stocks
) {

    public record StockFlowApiRequest(
        @JsonProperty("stock_code") String stockCode,
        List<FlowDayApiItem> days
    ) {
    }

    public record FlowDayApiItem(
        String date,
        @Nullable Double volume,
        @JsonProperty("foreign_net") @Nullable Double foreignNet,
        @JsonProperty("institution_net") @Nullable Double institutionNet,
        @JsonProperty("pension_net") @Nullable Double pensionNet,
        @JsonProperty("trust_net") @Nullable Double trustNet
    ) {
    }
}
