export interface ScoreResponse {
  stockCode: string
  scoreDate: string
  trendScore: number | null
  meanReversionScore: number | null
  compositeScore: number | null
  // v3.0부터 도입 - 같은 날짜·같은 모집단(국내/해외) 대비 상대 순위
  // (0~100, 높을수록 상위). 등급(grade)은 이 값이 아니라 compositeScore
  // (절대점수) 기준으로 매겨진다(2026-09-16 재검토 - 등급을 백분위 기준
  // 으로 매기면 시장 전체가 나쁜 날에도 상위 10%가 기계적으로 STRONG_BUY가
  // 되는 문제가 있었음) - 화면에는 compositeScore/grade와 이 값을
  // "원점수"/"상위 N%"로 둘 다 동등하게 병기한다.
  trendPercentile: number | null
  meanReversionPercentile: number | null
  compositePercentile: number | null
  grade: string | null
  divergenceFlag: boolean | null
  divergenceMessage: string | null
  insufficientData: boolean
}

// 홈 "내 관심종목" 카드 - 최신 스코어의 사분면과 직전 산출일의 사분면. 스코어가 없으면 점수·사분면이 모두 null이다.
export interface WatchlistStateResponse {
  stockCode: string
  stockName: string
  trendScore: number | null
  meanReversionScore: number | null
  quadrant: string | null
  previousQuadrant: string | null
}

export interface ScoreRankingResponse {
  stockCode: string
  stockName: string
  sector: string
  scoreDate: string
  trendScore: number | null
  meanReversionScore: number | null
  compositeScore: number | null
  trendPercentile: number | null
  meanReversionPercentile: number | null
  compositePercentile: number | null
  grade: string | null
  insufficientData: boolean
  // 로컬 stock 테이블에 있는 종목만 채워짐(MarketRankingResponse와 동일한
  // 이유) - null이면 buildStockLogoUrl로 폴백.
  logoUrl: string | null
  overseas: boolean
  // 최근 20거래일 일평균 거래대금(원/달러) - 유동성 필터를 통과한 종목만
  // 랭킹에 노출되므로, 사용자가 왜 이 종목이 보이는지 납득할 수 있게 함께 보여준다.
  // 시세라서 관리자에게만 값이 오고 그 외에는 항상 null이다.
  avgTradingValue: number | null
  // 기간 정렬(1주 이상)일 때만 채워지는 "기간 시작 대비 종합점수(원점수) 변화량" -
  // 실시간/1일 정렬에서는 null.
  scoreChange: number | null
}
