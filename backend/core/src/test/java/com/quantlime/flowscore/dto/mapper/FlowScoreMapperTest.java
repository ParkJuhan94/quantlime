package com.quantlime.flowscore.dto.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.infra.python.dto.FlowScoreBatchApiRequest.FlowDayApiItem;
import com.quantlime.infra.python.dto.FlowScoreBatchApiRequest.StockFlowApiRequest;
import com.quantlime.price.domain.DomesticDailyPrice;
import com.quantlime.tradingflow.domain.InstitutionBreakdown;
import com.quantlime.tradingflow.domain.InvestorVolume;
import com.quantlime.tradingflow.domain.StockInvestorTrading;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class FlowScoreMapperTest {

    private static final String CODE = "005930";
    private static final LocalDate D1 = LocalDate.of(2026, 12, 3);
    private static final LocalDate D2 = LocalDate.of(2026, 12, 4);
    private static final LocalDate D3 = LocalDate.of(2026, 12, 5);

    private static DomesticDailyPrice price(LocalDate date, long volume) {
        return DomesticDailyPrice.of(CODE, date, 100L, 110L, 90L, 105L, volume);
    }

    private static StockInvestorTrading confirmed(LocalDate date) {
        InstitutionBreakdown breakdown = InstitutionBreakdown.builder()
            .trustNetBuyVolume(30L).pensionFundNetBuyVolume(121L).build();
        return StockInvestorTrading.of(CODE, date, date.atTime(18, 5), InvestorVolume.of(0, 0, -200),
            InvestorVolume.of(500, 400, 100), InvestorVolume.of(300, 200, 100), breakdown,
            null, null, null);
    }

    private static StockInvestorTrading provisional(LocalDate date) {
        return StockInvestorTrading.of(CODE, date, date.atTime(14, 35), null,
            InvestorVolume.of(500, 400, 100), InvestorVolume.of(300, 200, 100), null, null, null, null);
    }

    @Test
    @DisplayName("[일봉 날짜 기준으로 수급을 왼쪽 조인하고 날짜 오름차순으로 만든다]")
    void toStockFlowApiRequest_leftJoinsTradingOntoPricesAscending() {
        // given: 일봉은 내림차순(리포지토리 반환 순서), D2에는 수급이 없다
        List<DomesticDailyPrice> prices = List.of(price(D3, 3000), price(D2, 2000), price(D1, 1000));
        List<StockInvestorTrading> tradings = List.of(confirmed(D1), confirmed(D3));

        // when
        StockFlowApiRequest request = FlowScoreMapper.toStockFlowApiRequest(CODE, prices, tradings);

        // then
        assertThat(request.stockCode()).isEqualTo(CODE);
        assertThat(request.days()).extracting(FlowDayApiItem::date)
            .containsExactly("2026-12-03", "2026-12-04", "2026-12-05");
        FlowDayApiItem first = request.days().get(0);
        assertThat(first.volume()).isEqualTo(1000.0);
        assertThat(first.foreignNet()).isEqualTo(100.0);
        assertThat(first.institutionNet()).isEqualTo(100.0);
        assertThat(first.pensionNet()).isEqualTo(121.0);
        assertThat(first.trustNet()).isEqualTo(30.0);
        FlowDayApiItem noTrading = request.days().get(1);
        assertThat(noTrading.volume()).isEqualTo(2000.0);
        assertThat(noTrading.foreignNet()).isNull();
        assertThat(noTrading.institutionNet()).isNull();
    }

    @Test
    @DisplayName("[잠정 기록은 기관 세부가 없어 연기금·투신만 null이고 외국인·기관은 값이 있다]")
    void toStockFlowApiRequest_provisionalRowHasNullBreakdownOnly() {
        StockFlowApiRequest request = FlowScoreMapper.toStockFlowApiRequest(
            CODE, List.of(price(D1, 1000)), List.of(provisional(D1)));

        FlowDayApiItem day = request.days().get(0);
        assertThat(day.foreignNet()).isEqualTo(100.0);
        assertThat(day.institutionNet()).isEqualTo(100.0);
        assertThat(day.pensionNet()).isNull();
        assertThat(day.trustNet()).isNull();
    }

    @Test
    @DisplayName("[수급에만 있고 일봉이 없는 날은 요청에 포함하지 않는다]")
    void toStockFlowApiRequest_ignoresTradingWithoutPrice() {
        StockFlowApiRequest request = FlowScoreMapper.toStockFlowApiRequest(
            CODE, List.of(price(D1, 1000)), List.of(confirmed(D1), confirmed(D2)));

        assertThat(request.days()).hasSize(1);
    }
}
