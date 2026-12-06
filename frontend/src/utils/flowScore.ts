import type { StockFlowScoreResponse } from '../types/stock'

// 종목 상세 수급 점수 카드의 순수 함수들. 점수는 0~100 표시 지표이며 매수 신호가 아니다(검증 결과, 값이 높았던 종목이 이후
// 시장 대비 덜 오른 경향) - 상승/하락 색(빨강/파랑)을 쓰지 않고 중립 색으로만 그린다.

export type FlowScoreKey = keyof Omit<StockFlowScoreResponse, 'tradeDate'>

export interface FlowScoreColumn {
  id: FlowScoreKey
  label: string
}

// 순서: 외국인+기관 합산(주 지표) · 외국인 · 기관 · 연기금 · 투신
export const FLOW_SCORE_COLUMNS: FlowScoreColumn[] = [
  { id: 'smartMoney', label: '외국인+기관' },
  { id: 'foreign', label: '외국인' },
  { id: 'institution', label: '기관' },
  { id: 'pensionFund', label: '연기금' },
  { id: 'investmentTrust', label: '투신' },
]

export const FLOW_SCORE_WARNING =
  '외국인·기관 순매수의 강도와 지속성을 0~100으로 나타낸 값입니다. 검증 결과 이 값이 높았던 종목이 이후 시장 대비 덜 오른 경향이 있어, 매수 신호로 쓰지 마세요.'

// 값이 없으면(윈도우에 결측) '-'. 소수점은 의미가 없어 반올림한다.
export function formatFlowScore(value: number | null | undefined): string {
  return value == null ? '-' : String(Math.round(value))
}

// 막대 너비(%) - 0~100으로 자르고 값이 없으면 0.
export function flowScoreBarPercent(value: number | null | undefined): number {
  if (value == null) return 0
  return Math.min(100, Math.max(0, value))
}

// 5개 후보가 전부 비었으면 보여줄 게 없다(워밍업 미달 등).
export function hasAnyFlowScore(score: StockFlowScoreResponse): boolean {
  return FLOW_SCORE_COLUMNS.some((column) => score[column.id] != null)
}
