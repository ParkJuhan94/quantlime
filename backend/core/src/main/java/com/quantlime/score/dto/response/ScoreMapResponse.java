package com.quantlime.score.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 홈 신호 지도용 좌표. 사분면 4개를 항상 {@code Quadrant} 순서로 주고, 스코어가 없으면 날짜는 null, 종목은 빈 배열이다.
 * 비로그인도 받는 응답이라 시세를 넣지 않는다.
 *
 * <p>종목을 사분면별로 묶어 주는 이유: 점수를 소수 첫째 자리로 줄여 보내므로(50.04 → 50.0) 받는 쪽이 점수로 사분면을
 * 다시 계산하면 경계 근처에서 어긋난다.
 */
public record ScoreMapResponse(
    @JsonFormat(pattern = "yyyy-MM-dd", timezone = "Asia/Seoul") @Nullable LocalDate scoreDate,
    // 직전 산출일 - 비교하지 않으면(ScoreMapService 참고) null이고 change도 모두 null이다
    @JsonFormat(pattern = "yyyy-MM-dd", timezone = "Asia/Seoul") @Nullable LocalDate previousScoreDate,
    List<QuadrantStocksResponse> quadrants
) {

    public record QuadrantStocksResponse(
        // 사분면 표시명(Quadrant.label)
        String quadrant,
        int count,
        // 두 산출일에 모두 스코어가 있는 종목만으로 센 종목 수 변화. 네 사분면을 더하면 0이다.
        @Nullable Integer change,
        List<PointResponse> points
    ) {
    }

    /**
     * {@code [종목코드, 종목명, 추세추종, 평균회귀]} 배열로 나간다 - 해외는 3,700종목 가까이라 필드 이름을 반복하면 응답이
     * 세 배 가까이 커진다(로컬 실측 465KB → 158KB).
     */
    @JsonFormat(shape = JsonFormat.Shape.ARRAY)
    @JsonPropertyOrder({"stockCode", "stockName", "trendScore", "meanReversionScore"})
    public record PointResponse(
        String stockCode,
        String stockName,
        double trendScore,
        double meanReversionScore
    ) {
    }
}
