package com.quantlime.flowscore.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.quantlime.flowscore.domain.StockFlowScore;
import com.quantlime.support.DataJpaTestSupport;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/** 후보 컬럼명(예약어 {@code foreign} 회피)과 (종목, 거래일) 유니크 제약은 실제 DB에서만 확인된다. */
@Tag("integration")
class StockFlowScoreRepositoryTest extends DataJpaTestSupport {

    private static final String CODE = "005930";

    @Autowired
    private StockFlowScoreRepository repository;

    @Test
    @DisplayName("[후보 5개가 컬럼별로 저장·조회되고 null 후보도 그대로 round-trip 한다]")
    void saveAndFind_roundTripsFiveCandidatesWithNulls() {
        repository.saveAndFlush(StockFlowScore.of(CODE, LocalDate.of(2026, 12, 5), 61.5, 55.0, 70.0, null, 33.3));

        StockFlowScore found = repository.findTopByStockCodeOrderByTradeDateDesc(CODE).orElseThrow();

        assertThat(found.getSmartMoney()).isEqualTo(61.5);
        assertThat(found.getForeignInvestor()).isEqualTo(55.0);
        assertThat(found.getInstitution()).isEqualTo(70.0);
        assertThat(found.getPensionFund()).isNull();
        assertThat(found.getInvestmentTrust()).isEqualTo(33.3);
    }

    @Test
    @DisplayName("[최신 행은 거래일이 가장 늦은 행이고 전체 최신 거래일도 조회된다]")
    void findLatest_returnsNewestTradeDate() {
        repository.saveAndFlush(StockFlowScore.of(CODE, LocalDate.of(2026, 12, 4), 40.0, null, null, null, null));
        repository.saveAndFlush(StockFlowScore.of(CODE, LocalDate.of(2026, 12, 5), 50.0, null, null, null, null));
        repository.saveAndFlush(StockFlowScore.of("000660", LocalDate.of(2026, 12, 3), 60.0, null, null, null, null));

        assertThat(repository.findTopByStockCodeOrderByTradeDateDesc(CODE).orElseThrow().getSmartMoney())
            .isEqualTo(50.0);
        assertThat(repository.findLatestTradeDate()).contains(LocalDate.of(2026, 12, 5));
        List<StockFlowScore> range = repository.findByStockCodeAndTradeDateBetween(
            CODE, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 5));
        assertThat(range).hasSize(1);
    }

    @Test
    @DisplayName("[구간 행 수는 양 끝 거래일을 포함해 전 종목을 세고 구간 밖은 세지 않는다]")
    void countByTradeDateBetween_isInclusive() {
        repository.saveAndFlush(StockFlowScore.of(CODE, LocalDate.of(2026, 12, 3), 40.0, null, null, null, null));
        repository.saveAndFlush(StockFlowScore.of(CODE, LocalDate.of(2026, 12, 4), 40.0, null, null, null, null));
        repository.saveAndFlush(StockFlowScore.of("000660", LocalDate.of(2026, 12, 5), 60.0, null, null, null, null));

        assertThat(repository.countByTradeDateBetween(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 5)))
            .isEqualTo(2);
        assertThat(repository.countByTradeDateBetween(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7))).isZero();
    }

    @Test
    @DisplayName("[같은 종목·거래일을 중복 저장하면 유니크 제약으로 거부된다]")
    void save_duplicateStockAndDate_isRejected() {
        repository.saveAndFlush(StockFlowScore.of(CODE, LocalDate.of(2026, 12, 5), 40.0, null, null, null, null));

        assertThatThrownBy(() -> repository.saveAndFlush(
            StockFlowScore.of(CODE, LocalDate.of(2026, 12, 5), 41.0, null, null, null, null)))
            .isInstanceOf(DataIntegrityViolationException.class);
    }
}
