import type { BacktestResponse } from '../types/backtest'
import { daysAgo } from './dateFilter'

const SUMMARY_HORIZON_DAYS = 20
// 백테스트는 매주 돈다. 한 달 넘게 갱신되지 않은 결과는 지금 점수 공식의 결과가 아닐 수 있어 쓰지 않는다.
const MAX_AGE_DAYS = 30

export interface BacktestAxisSummary {
  label: string
  rankIc: number
  low: number
  high: number
}

/** 20거래일 뒤 초과수익률과의 상관(Rank IC)만 추린다. 쓸 수 있는 결과가 없으면 null. */
export function summarizeBacktest(backtest: BacktestResponse | undefined): BacktestAxisSummary[] | null {
  if (!backtest?.backtestDate || daysAgo(backtest.backtestDate) > MAX_AGE_DAYS) return null
  // 서버 순서와 무관하게 다른 카드처럼 추세추종을 먼저 둔다.
  const ordered = [...backtest.axes].sort((a, b) => Number(b.axis === 'TREND') - Number(a.axis === 'TREND'))
  const axes = ordered.flatMap((axis) => {
    const horizon = axis.horizons.find((item) => item.horizonDays === SUMMARY_HORIZON_DAYS)
    if (horizon?.rankIc == null || horizon.rankIcCiLow == null || horizon.rankIcCiHigh == null) return []
    return [{ label: axis.axisLabel, rankIc: horizon.rankIc, low: horizon.rankIcCiLow, high: horizon.rankIcCiHigh }]
  })
  return axes.length > 0 ? axes : null
}

function isInconclusive({ low, high }: BacktestAxisSummary): boolean {
  return low <= 0 && high >= 0
}

/** 두 점수 모두 효과를 말할 수 없으면 그 결론을 제목으로 올린다. */
export function backtestTitle(axes: BacktestAxisSummary[]): string {
  return axes.every(isInconclusive) ? '이 종목에서 점수가 맞았다고 말하기 어렵습니다' : '과거에 점수가 맞았나'
}

/** 결과를 과장하지 않고 문장으로 옮긴다 - 오차 범위에 0이 들어 있으면 효과를 말하지 않는다. */
export function describeBacktest(axes: BacktestAxisSummary[]): string {
  if (axes.every(isInconclusive)) {
    return `${axes.length > 1 ? '두 점수 모두 ' : ''}오차 범위(회색 막대)에 0이 들어 있습니다.`
  }
  return axes
    .map((axis) =>
      isInconclusive(axis)
        ? `${axis.label} 점수는 효과가 있다고 말하기 어렵습니다.`
        : `${axis.label} 점수가 높았던 날은 이후 수익률이 시장보다 ${axis.rankIc > 0 ? '높은' : '낮은'} 편이었습니다.`,
    )
    .join(' ')
}

export function formatRankIc(value: number): string {
  return `${value < 0 ? '−' : '+'}${Math.abs(value).toFixed(2)}`
}
