package com.quantlime.flowscore.implement;

import com.quantlime.flowscore.domain.StockFlowScore;
import com.quantlime.flowscore.repository.StockFlowScoreRepository;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class StockFlowScoreReader {

    private final StockFlowScoreRepository stockFlowScoreRepository;

    public Optional<StockFlowScore> findLatest(String stockCode) {
        return stockFlowScoreRepository.findTopByStockCodeOrderByTradeDateDesc(stockCode);
    }

    /** 전 종목을 통틀어 {@code [from, to]} 거래일에 저장된 점수 행 수. */
    public long countBetween(LocalDate from, LocalDate to) {
        return stockFlowScoreRepository.countByTradeDateBetween(from, to);
    }

    /** 전 종목을 통틀어 계산된 가장 최근 거래일 - 수급 점수 Job이 따라잡을 구간의 시작을 정하는 데 쓴다. */
    public Optional<LocalDate> findLatestTradeDate() {
        return stockFlowScoreRepository.findLatestTradeDate();
    }
}
