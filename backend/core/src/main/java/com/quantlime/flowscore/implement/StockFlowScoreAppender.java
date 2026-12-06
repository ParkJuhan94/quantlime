package com.quantlime.flowscore.implement;

import com.quantlime.flowscore.domain.StockFlowScore;
import com.quantlime.flowscore.repository.StockFlowScoreRepository;
import com.quantlime.infra.python.dto.FlowScoreSeriesBatchApiResponse.DailyFlowScoreApiResponse;
import com.quantlime.infra.python.dto.FlowScoreSeriesBatchApiResponse.StockFlowScoreSeriesApiResponse;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 퀀트 엔진 응답을 {@link StockFlowScore}로 upsert하는 구현 레이어. {@code ScoreAppender}와 같은 이유로 저장만 별도 빈·트랜잭션이다
 * (엔진 HTTP 대기 중 DB 커넥션을 붙들지 않는다). 종목 하나의 저장 실패가 나머지 저장을 막지 않게 종목별로 격리하고,
 * 종목마다 flush+clear해 영속성 컨텍스트가 청크 크기만큼 누적되지 않게 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockFlowScoreAppender {

    private final StockFlowScoreRepository stockFlowScoreRepository;
    private final EntityManager entityManager;

    /** {@code [from, to]} 안의 날짜만 저장한다 - 앞쪽은 워밍업용 계산 구간이라 저장 대상이 아니다. */
    @Transactional
    public void saveAll(List<StockFlowScoreSeriesApiResponse> results, LocalDate from, LocalDate to) {
        for (StockFlowScoreSeriesApiResponse result : results) {
            try {
                saveSeries(result.stockCode(), result.dailyScores(), from, to);
            } catch (Exception e) {
                log.error("수급 점수 저장 실패(해당 종목만 스킵하고 계속): stockCode={}, error={}",
                    result.stockCode(), e.getMessage(), e);
            } finally {
                entityManager.flush();
                entityManager.clear();
            }
        }
    }

    private void saveSeries(String stockCode, List<DailyFlowScoreApiResponse> dailyScores,
                            LocalDate from, LocalDate to) {
        Map<LocalDate, StockFlowScore> existingByDate = new HashMap<>();
        stockFlowScoreRepository.findByStockCodeAndTradeDateBetween(stockCode, from, to)
            .forEach(row -> existingByDate.put(row.getTradeDate(), row));

        for (DailyFlowScoreApiResponse row : dailyScores) {
            LocalDate tradeDate = LocalDate.parse(row.date());
            if (tradeDate.isBefore(from) || tradeDate.isAfter(to)) {
                continue;
            }
            StockFlowScore existing = existingByDate.get(tradeDate);
            if (existing != null) {
                // 값이 사라진 날(수급이 재수집돼 윈도우에 결측이 생김)도 그대로 덮어써 낡은 점수가 남지 않게 한다
                existing.updateFrom(row.smartMoney(), row.foreign(), row.institution(),
                    row.pensionFund(), row.investmentTrust());
            } else if (!StockFlowScore.hasNoValue(row.smartMoney(), row.foreign(), row.institution(),
                row.pensionFund(), row.investmentTrust())) {
                stockFlowScoreRepository.save(StockFlowScore.of(stockCode, tradeDate, row.smartMoney(),
                    row.foreign(), row.institution(), row.pensionFund(), row.investmentTrust()));
            }
        }
    }
}
