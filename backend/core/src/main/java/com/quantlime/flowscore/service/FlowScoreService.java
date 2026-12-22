package com.quantlime.flowscore.service;

import com.quantlime.flowscore.dto.mapper.FlowScoreMapper;
import com.quantlime.flowscore.dto.response.StockFlowScoreResponse;
import com.quantlime.flowscore.implement.FlowScoreEngineProcessor;
import com.quantlime.flowscore.implement.StockFlowScoreAppender;
import com.quantlime.flowscore.implement.StockFlowScoreReader;
import com.quantlime.infra.python.dto.FlowScoreBatchApiRequest.StockFlowApiRequest;
import com.quantlime.price.domain.DomesticDailyPrice;
import com.quantlime.price.implement.DailyPriceReader;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.service.StockMasterService;
import com.quantlime.tradingflow.implement.StockInvestorTradingReader;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 국내 종목의 수급 점수(표시 지표)를 계산·조회한다. 계산은 quant-engine HTTP 호출을 트랜잭션 밖에서 수행한다는
 * {@code ScoreService}의 원칙을 그대로 따른다 - 이 클래스의 {@link #recalculateChunk}는 트랜잭션으로 묶지 않고 저장만
 * {@link StockFlowScoreAppender}의 자체 트랜잭션으로 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlowScoreService {

    /**
     * 점수는 첫 값이 나오기까지 79거래일이 필요하고(엔진 {@code FLOW_WARMUP_TRADING_DAYS}) 윈도우 안 결측 날은 NaN이 되므로
     * 여유를 두고 약 120거래일(달력 190일)을 {@code from} 앞쪽에서 읽는다.
     */
    static final int WARMUP_CALENDAR_DAYS = 190;

    private final StockMasterService stockMasterService;
    private final DailyPriceReader dailyPriceReader;
    private final StockInvestorTradingReader stockInvestorTradingReader;
    private final FlowScoreEngineProcessor flowScoreEngineProcessor;
    private final StockFlowScoreAppender stockFlowScoreAppender;
    private final StockFlowScoreReader stockFlowScoreReader;

    /**
     * 종목 묶음의 {@code [from, to]} 날짜 수급 점수를 계산해 upsert한다. 예외를 삼키지 않고 호출자에게 던진다 - Spring Batch
     * Job이 청크 실패를 retry/skip/restart 정책으로 직접 판단하기 위함이다.
     */
    public void recalculateChunk(List<String> stockCodes, LocalDate from, LocalDate to) {
        LocalDate readFrom = from.minusDays(WARMUP_CALENDAR_DAYS);
        Map<String, List<DomesticDailyPrice>> pricesByStockCode =
            dailyPriceReader.findDomesticBetweenForCodes(stockCodes, readFrom, to).stream()
                .collect(Collectors.groupingBy(DomesticDailyPrice::getStockCode));
        if (pricesByStockCode.isEmpty()) {
            log.info("수급 점수 계산 스킵: 일봉 이력이 있는 종목 없음, stockCodes={}", stockCodes);
            return;
        }

        List<StockFlowApiRequest> requests = pricesByStockCode.entrySet().stream()
            .map(entry -> FlowScoreMapper.toStockFlowApiRequest(entry.getKey(), entry.getValue(),
                stockInvestorTradingReader.findBetween(entry.getKey(), readFrom, to)))
            .toList();

        stockFlowScoreAppender.saveAll(flowScoreEngineProcessor.calculate(requests), from, to);
        log.info("수급 점수 계산 완료: 대상종목수={}, from={}, to={}", requests.size(), from, to);
    }

    /** 종목의 최신 수급 점수. 해외 종목이거나 아직 계산된 값이 없으면 비어 있다. */
    @Transactional(readOnly = true)
    public Optional<StockFlowScoreResponse> getLatest(String stockCode) {
        Stock stock = stockMasterService.getStockByCode(stockCode);
        if (!stock.getMarketType().isDomestic()) {
            return Optional.empty();
        }
        return stockFlowScoreReader.findLatest(stock.getStockCode())
            .map(FlowScoreMapper::toStockFlowScoreResponse);
    }

    /** 전 종목을 통틀어 {@code [from, to]} 거래일에 저장된 점수 행 수 - 배치가 실제로 값을 남겼는지 확인할 때 쓴다. */
    public long countCalculatedBetween(LocalDate from, LocalDate to) {
        return stockFlowScoreReader.countBetween(from, to);
    }

    /** 전 종목을 통틀어 계산된 가장 최근 거래일 - 일 배치 Job의 시작일을 정할 때 쓴다. */
    public Optional<LocalDate> findLatestCalculatedTradeDate() {
        return stockFlowScoreReader.findLatestTradeDate();
    }
}
