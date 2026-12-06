export interface StockDetailResponse {
  id: number
  stockCode: string
  stockName: string
  marketType: string
  listingStatus: string
  sector: string
  logoUrl: string
}

export interface PageResponse<T> {
  content: T[]
  size: number
  hasNext: boolean
}

export interface CurrentPriceResponse {
  stockCode: string
  price: number | null
  changeRate: number | null
  currency: string | null
  timestamp: string | null
}

export interface DailyChartResponse {
  tradeDate: string
  open: number
  high: number
  low: number
  close: number
  volume: number
}

// 네이버 금융 비공식 API 특성상 개별 필드가 없을 수 있어 전부 nullable -
// 값이 없는 항목은 프론트에서 조용히 숨긴다.
export interface StockFundamentalsResponse {
  marketCap: number | null
  per: number | null
  forwardPer: number | null
  pbr: number | null
  psr: number | null
  debtRatio: number | null
}

export interface OrderbookLevel {
  price: number | null
  volume: number | null
}

// asks는 낮은 가격순, bids는 높은 가격순(토스 응답 그대로).
export interface OrderbookResponse {
  timestamp: string | null
  currency: 'KRW' | 'USD'
  asks: OrderbookLevel[]
  bids: OrderbookLevel[]
}

export interface TradeResponse {
  price: number | null
  volume: number | null
  timestamp: string
  currency: 'KRW' | 'USD'
}

// 가격제한이 없는 시장(미국 등)은 상/하한가가 null.
export interface PriceLimitResponse {
  upperLimitPrice: number | null
  lowerLimitPrice: number | null
  currency: 'KRW' | 'USD'
}

export interface StockWarningResponse {
  warningType: string
  label: string
  exchange: string | null
  startDate: string | null
  endDate: string | null
}

// time은 epoch 초(UTC), candles는 시간 오름차순. nextBefore는 더 과거 페이지의 커서(null이면 끝).
export interface MinuteCandle {
  time: number
  open: number
  high: number
  low: number
  close: number
  volume: number
}

export interface MinuteChartResponse {
  candles: MinuteCandle[]
  nextBefore: string | null
}

// 국내 종목 일별 투자자 순매수 거래량(주). 개인·기타법인은 당일 장중 잠정 기록에서 null이고 저녁에 확정된다(confirmed).
// 외국인 보유율은 소수 비율(0.5089 = 50.89%). 해외 종목은 서버가 빈 배열을 돌려준다.
export interface InstitutionBreakdown {
  financialInvestmentNetBuyVolume: number
  insuranceNetBuyVolume: number
  trustNetBuyVolume: number
  privateEquityFundNetBuyVolume: number
  bankNetBuyVolume: number
  otherFinancialInstitutionNetBuyVolume: number
  pensionFundNetBuyVolume: number
}

// 종목 수급 점수(0~100) - 외국인·기관 순매수의 강도와 지속성을 합친 표시 지표. 계산 윈도우에 결측이 있으면 해당 값은 null.
// 서버가 204(해외 종목·미계산)를 주면 클라이언트는 null로 다룬다.
export interface StockFlowScoreResponse {
  tradeDate: string
  smartMoney: number | null
  foreign: number | null
  institution: number | null
  pensionFund: number | null
  investmentTrust: number | null
}

export interface StockInvestorTradingResponse {
  tradeDate: string
  individualNetBuyVolume: number | null
  foreignerNetBuyVolume: number
  institutionNetBuyVolume: number
  otherCorporationNetBuyVolume: number | null
  // 기관 세부 7개 분류 - 당일 잠정 기록(그리고 세부 저장 이전에 쌓인 행)에는 null.
  institutionBreakdown: InstitutionBreakdown | null
  foreignerHoldingRate: number | null
  confirmed: boolean
}
