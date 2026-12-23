package com.quantlime.score.monitor;

import com.quantlime.score.domain.PeerGroup;
import com.quantlime.stock.domain.MarketType;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 피어그룹 하나의 스코어 신선도 측정값. Grafana 게이지와 관리자 운영 상태 화면이 같은 값을 쓴다.
 *
 * @param latestDate   그룹 최신 스코어일. 스코어가 하나도 없으면 null
 * @param expectedDate 지금 나와 있어야 하는 스코어일. 해외 장 달력을 못 받아 알 수 없으면 null(지연으로 보지 않는다)
 * @param overdue      최신 스코어일이 기대일보다 이르면 true
 */
public record ScoreGroupFreshness(
    PeerGroup group,
    @Nullable LocalDate latestDate,
    @Nullable LocalDate expectedDate,
    boolean overdue,
    long latestStocks,
    long normalizedStocks,
    List<MarketCoverage> markets) {

    /** 시장 하나의 채움 정도 - 그룹 최신 스코어일에 스코어가 있는 종목 수와 대상(상장·가격지원) 종목 수. */
    public record MarketCoverage(MarketType market, long scoredStocks, long targetStocks) {

        /** 대상 종목이 없으면 NaN(알림 비교식이 거짓이 된다). */
        double ratio() {
            return targetStocks == 0 ? Double.NaN : (double) scoredStocks / targetStocks;
        }
    }
}
