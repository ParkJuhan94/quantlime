package com.quantlime.flowscore.dto.mapper;

import static lombok.AccessLevel.PRIVATE;

import com.quantlime.flowscore.domain.StockFlowScore;
import com.quantlime.flowscore.dto.response.StockFlowScoreResponse;
import com.quantlime.infra.python.dto.FlowScoreBatchApiRequest.FlowDayApiItem;
import com.quantlime.infra.python.dto.FlowScoreBatchApiRequest.StockFlowApiRequest;
import com.quantlime.price.domain.DomesticDailyPrice;
import com.quantlime.tradingflow.domain.InstitutionBreakdown;
import com.quantlime.tradingflow.domain.InvestorVolume;
import com.quantlime.tradingflow.domain.StockInvestorTrading;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

@NoArgsConstructor(access = PRIVATE)
public final class FlowScoreMapper {

    /**
     * 일봉(거래량) 날짜를 기준으로 그날의 투자자 순매수를 왼쪽 조인한다 - 연구({@code flow_score_study.py})와 같은 방식이라
     * 수급이 없는 날은 순매수가 null(엔진에서 NaN)이 되고, 일봉이 없는 날은 행 자체가 없다. 날짜 오름차순으로 만든다.
     */
    public static StockFlowApiRequest toStockFlowApiRequest(
        String stockCode, List<DomesticDailyPrice> prices, List<StockInvestorTrading> tradings) {
        Map<LocalDate, StockInvestorTrading> tradingByDate = new HashMap<>();
        tradings.forEach(trading -> tradingByDate.put(trading.getTradeDate(), trading));

        List<FlowDayApiItem> days = prices.stream()
            .sorted(Comparator.comparing(DomesticDailyPrice::getTradeDate))
            .map(price -> toFlowDayApiItem(price, tradingByDate.get(price.getTradeDate())))
            .toList();
        return new StockFlowApiRequest(stockCode, days);
    }

    private static FlowDayApiItem toFlowDayApiItem(DomesticDailyPrice price, @Nullable StockInvestorTrading trading) {
        Double volume = price.getVolume().doubleValue();
        if (trading == null) {
            return new FlowDayApiItem(price.getTradeDate().toString(), volume, null, null, null, null);
        }
        InstitutionBreakdown breakdown = trading.getInstitutionBreakdown();
        return new FlowDayApiItem(
            price.getTradeDate().toString(),
            volume,
            netBuy(trading.getForeigner()),
            netBuy(trading.getInstitution()),
            breakdown == null ? null : toDouble(breakdown.getPensionFundNetBuyVolume()),
            breakdown == null ? null : toDouble(breakdown.getTrustNetBuyVolume()));
    }

    private static @Nullable Double netBuy(InvestorVolume volume) {
        return toDouble(volume.getNetBuyVolume());
    }

    private static @Nullable Double toDouble(@Nullable Long value) {
        return value == null ? null : value.doubleValue();
    }

    public static StockFlowScoreResponse toStockFlowScoreResponse(StockFlowScore score) {
        return new StockFlowScoreResponse(
            score.getTradeDate(),
            score.getSmartMoney(),
            score.getForeignInvestor(),
            score.getInstitution(),
            score.getPensionFund(),
            score.getInvestmentTrust());
    }
}
