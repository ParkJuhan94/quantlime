package com.quantlime.score.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 종목 상세의 점수 흐름·이동 경로용 이력. 산출일 오름차순이고, 이력이 없으면 빈 배열이다.
 * 비로그인도 받는 응답이라 시세(종가 등)를 넣지 않는다.
 */
public record ScoreHistoryResponse(
    String stockCode,
    List<ScorePointResponse> points
) {

    public record ScorePointResponse(
        @JsonFormat(pattern = "yyyy-MM-dd", timezone = "Asia/Seoul") LocalDate scoreDate,
        @Nullable Double trendScore,
        @Nullable Double meanReversionScore,
        // 사분면 표시명(Quadrant.label) - 두 점수 중 하나라도 없으면 null
        @Nullable String quadrant
    ) {
    }
}
