package com.quantlime.flowscore.repository;

import com.quantlime.flowscore.domain.StockFlowScore;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface StockFlowScoreRepository extends JpaRepository<StockFlowScore, Long> {

    Optional<StockFlowScore> findTopByStockCodeOrderByTradeDateDesc(String stockCode);

    List<StockFlowScore> findByStockCodeAndTradeDateBetween(String stockCode, LocalDate from, LocalDate to);

    long countByTradeDateBetween(LocalDate from, LocalDate to);

    @Query("select max(s.tradeDate) from StockFlowScore s")
    Optional<LocalDate> findLatestTradeDate();
}
