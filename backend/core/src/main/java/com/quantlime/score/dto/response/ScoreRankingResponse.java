package com.quantlime.score.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

public record ScoreRankingResponse(
    String stockCode,
    String stockName,
    String sector,
    @JsonFormat(pattern = "yyyy-MM-dd", timezone = "Asia/Seoul") LocalDate scoreDate,
    Double trendScore,
    Double meanReversionScore,
    Double compositeScore,
    // v3.0부터 도입 - 같은 날짜·같은 모집단(국내/해외) 대비 상대 순위
    // (0~100, 높을수록 상위). compositePercentile은 compositeScore의 순위가 아니라 두 축 백분위의 평균을
    // 다시 순위로 만든 값이라 둘의 순서가 다르다. 랭킹 정렬·화면 표시의 기준값은 이 값이고,
    // compositeScore(원점수)는 참고용으로 함께 내려준다 - 절대 점수만으로는
    // 분포가 40~60에 쏠려 변별력이 없었다(2026-09 감사 세션).
    Double trendPercentile,
    Double meanReversionPercentile,
    Double compositePercentile,
    @Nullable String grade,
    // 사분면 표시명(Quadrant.label) - 등급 대신 화면·알림에 보여준다. 이 필드가 생기기 전에 저장된 캐시에서는 null이다.
    @Nullable String quadrant,
    boolean insufficientData,
    @Nullable String logoUrl,
    boolean overseas,
    // 최근 20거래일 일평균 거래대금(원/달러, StockLiquidity 참고) - 스코어
    // 모드 랭킹에서 항상 "-"였던 거래대금 컬럼을 채운다(2026-09 감사
    // 세션 - 유동성 필터를 넣는 이상 사용자가 그 값을 봐야 왜 이 종목만
    // 보이는지 납득된다). 유동성 스냅샷이 아직 없는 종목은 null. 시세라서 ADMIN이
    // 아니면 ScoreController가 withoutMarketData()로 비운다.
    @Nullable Double avgTradingValue,
    // 기간 정렬(period=1w 등)일 때만 채워지는 "기간 시작 대비 종합점수(원점수)
    // 변화량" - 실시간/1일 정렬에서는 null. 과거 행의 백분위는 최신
    // 배치만 채워져 있어 비교할 수 없으므로 원점수(compositeScore) 차이를 쓴다.
    @Nullable Double scoreChange,
    // 저장된 일봉이 60거래일 미만일 때만 그 일수, 충분하면 null. 이력이 짧으면 지표 한두 개로 점수가 정해져
    // 0점이나 100점이 쉽게 나온다. 이 필드가 생기기 전에 저장된 캐시에서도 null이다.
    @Nullable Integer shortHistoryDays
) {

    /** ADMIN이 아닌 사용자에게 줄 응답 - 토스 시세에서 온 거래대금을 비운다(시세는 ADMIN만, 2026-12-17). */
    public ScoreRankingResponse withoutMarketData() {
        return new ScoreRankingResponse(
            stockCode, stockName, sector, scoreDate, trendScore, meanReversionScore, compositeScore,
            trendPercentile, meanReversionPercentile, compositePercentile, grade, quadrant, insufficientData,
            logoUrl, overseas, null, scoreChange, shortHistoryDays);
    }
}
