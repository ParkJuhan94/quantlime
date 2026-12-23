package com.quantlime.adminstatus.dto.response;

import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 운영 상태 - 점수와 수급.
 *
 * @param flowLatestTradeDate 저장된 투자자별 매매동향의 가장 최근 거래일. 하나도 없으면 null
 */
public record ScoreStatusResponse(
    List<GroupStatus> groups,
    @Nullable LocalDate flowLatestTradeDate) {

    /**
     * 국내·해외 중 한쪽의 점수 상태.
     *
     * @param expectedDate 지금 나와 있어야 하는 점수 날짜. 장 달력을 못 받아 알 수 없으면 null
     */
    public record GroupStatus(
        String group,
        @Nullable LocalDate latestDate,
        @Nullable LocalDate expectedDate,
        boolean overdue,
        long normalizedStocks,
        List<MarketStatus> markets) {
    }

    public record MarketStatus(String market, long scoredStocks, long targetStocks) {
    }
}
