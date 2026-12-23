import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { BacktestAxisCode, BacktestResponse } from '../types/backtest'
import { backtestTitle, describeBacktest, formatRankIc, summarizeBacktest } from './backtestSummary'

type Ic = [number | null, number | null, number | null]

function axis(code: BacktestAxisCode, axisLabel: string, [rankIc, rankIcCiLow, rankIcCiHigh]: Ic) {
  const horizon = { sampleSize: 100, buckets: [] }
  return {
    axis: code,
    axisLabel,
    scoreAutocorrelation: null,
    gradeFlipRate: null,
    horizons: [
      { ...horizon, horizonDays: 5, rankIc: 0.9, rankIcCiLow: 0.8, rankIcCiHigh: 1 },
      { ...horizon, horizonDays: 20, rankIc, rankIcCiLow, rankIcCiHigh },
    ],
  }
}

function backtest(trend: Ic, meanReversion: Ic, backtestDate: string | null = '2026-12-18'): BacktestResponse {
  return {
    stockCode: '005930',
    scoreVersion: 'v3.0',
    backtestDate,
    axes: [axis('TREND', '추세추종', trend), axis('MEAN_REVERSION', '평균회귀', meanReversion)],
    dailyScores: [],
  }
}

describe('backtestSummary', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(2026, 11, 22, 9))
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('20거래일 결과만 추린다', () => {
    expect(summarizeBacktest(backtest([0.4, -0.23, 0.49], [-0.46, -0.53, 0.07]))).toEqual([
      { label: '추세추종', rankIc: 0.4, low: -0.23, high: 0.49 },
      { label: '평균회귀', rankIc: -0.46, low: -0.53, high: 0.07 },
    ])
  })

  it('서버가 평균회귀를 먼저 줘도 추세추종을 앞에 둔다', () => {
    const response = backtest([0.4, -0.23, 0.49], [-0.46, -0.53, 0.07])
    response.axes.reverse()
    expect(summarizeBacktest(response)?.map((item) => item.label)).toEqual(['추세추종', '평균회귀'])
  })

  it('값이 비었거나, 결과가 없거나, 30일보다 오래되면 쓰지 않는다', () => {
    expect(summarizeBacktest(undefined)).toBeNull()
    expect(summarizeBacktest(backtest([null, null, null], [-0.02, null, null]))).toBeNull()
    expect(summarizeBacktest(backtest([0.4, 0.1, 0.5], [0.4, 0.1, 0.5], null))).toBeNull()
    expect(summarizeBacktest(backtest([0.4, 0.1, 0.5], [0.4, 0.1, 0.5], '2026-11-22'))).not.toBeNull()
    expect(summarizeBacktest(backtest([0.4, 0.1, 0.5], [0.4, 0.1, 0.5], '2026-11-21'))).toBeNull()
  })

  it('오차 범위에 0이 들어 있으면 효과를 말하지 않는다', () => {
    const both = summarizeBacktest(backtest([0.4, -0.23, 0.49], [-0.46, -0.53, 0.07]))
    expect(describeBacktest(both ?? [])).toBe('두 점수 모두 오차 범위(회색 막대)에 0이 들어 있습니다.')
    const single = summarizeBacktest(backtest([null, null, null], [-0.46, -0.53, 0]))
    expect(describeBacktest(single ?? [])).toMatch(/^오차 범위\(회색 막대\)에 0이/)
    expect(backtestTitle(both ?? [])).toBe('이 종목에서 점수가 맞았다고 말하기 어렵습니다')
  })

  it('0을 벗어난 축은 방향을 그대로 말한다', () => {
    const axes = summarizeBacktest(backtest([-0.34, -0.6, -0.24], [0.33, 0.27, 0.6]))
    expect(describeBacktest(axes ?? [])).toBe(
      '추세추종 점수가 높았던 날은 이후 수익률이 시장보다 낮은 편이었습니다. 평균회귀 점수가 높았던 날은 이후 수익률이 시장보다 높은 편이었습니다.',
    )
    expect(backtestTitle(axes ?? [])).toBe('과거에 점수가 맞았나')
  })

  it('부호를 항상 붙인다', () => {
    expect(formatRankIc(0.395)).toBe('+0.40')
    expect(formatRankIc(-0.46)).toBe('−0.46')
  })
})
