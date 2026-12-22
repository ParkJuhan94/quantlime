export interface ScoreResponse {
  stockCode: string
  scoreDate: string
  trendScore: number | null
  meanReversionScore: number | null
  compositeScore: number | null
  // v3.0부터 도입 - 같은 날짜·같은 모집단(국내/해외) 대비 상대 순위
  // (0~100, 높을수록 상위). 화면에는 "상위 N%"로 원점수와 함께 보여준다.
  // compositePercentile은 compositeScore의 순위가 아니다 - 두 축 백분위의 평균을 다시 순위로 만든 값이라 순서가 다르다.
  trendPercentile: number | null
  meanReversionPercentile: number | null
  compositePercentile: number | null
  // 절대점수 등급(매수/매도 5단계). 이후 수익률과의 관계가 확인되지 않아 화면에는 쓰지 않는다(2026-12-22).
  grade: string | null
  // 추세추종 x 평균회귀 사분면 이름(utils/quadrantStyle 참고).
  quadrant: string | null
  divergenceFlag: boolean | null
  divergenceMessage: string | null
  insufficientData: boolean
  // 일봉이 60거래일 미만일 때만 그 일수. 이력이 짧으면 점수가 0점이나 100점으로 쉽게 치우친다.
  shortHistoryDays: number | null
}

// 종목 상세의 점수 흐름·이동 경로용 이력. 산출일 오름차순이고 이력이 없으면 빈 배열이다.
export interface ScorePointResponse {
  scoreDate: string
  trendScore: number | null
  meanReversionScore: number | null
  quadrant: string | null
}

export interface ScoreHistoryResponse {
  stockCode: string
  points: ScorePointResponse[]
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

// 홈 신호 지도의 종목 하나 - 해외가 3,800종목이 넘어 필드 이름 없이 [종목코드, 종목명, 추세추종, 평균회귀] 배열로 온다.
export type ScoreMapPoint = [string, string, number, number]

export interface ScoreMapQuadrant {
  quadrant: string
  count: number
  // 직전 산출일 대비 종목 수 변화. 비교할 수 없는 날은 previousScoreDate와 함께 null이다.
  change: number | null
  // 점수가 반올림돼 있어 사분면을 다시 계산하면 경계에서 어긋난다 - 어느 묶음에 있는지로만 판단할 것
  points: ScoreMapPoint[]
}

export interface ScoreMapResponse {
  scoreDate: string | null
  previousScoreDate: string | null
  quadrants: ScoreMapQuadrant[]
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
  shortHistoryDays: number | null
}
