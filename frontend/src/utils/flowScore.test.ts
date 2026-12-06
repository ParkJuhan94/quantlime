import { describe, expect, it } from 'vitest'
import type { StockFlowScoreResponse } from '../types/stock'
import { FLOW_SCORE_COLUMNS, flowScoreBarPercent, formatFlowScore, hasAnyFlowScore } from './flowScore'

const EMPTY: StockFlowScoreResponse = {
  tradeDate: '2026-12-05',
  smartMoney: null,
  foreign: null,
  institution: null,
  pensionFund: null,
  investmentTrust: null,
}

describe('formatFlowScore', () => {
  it('값이 없으면 -, 있으면 반올림한 정수 문자열', () => {
    expect(formatFlowScore(null)).toBe('-')
    expect(formatFlowScore(undefined)).toBe('-')
    expect(formatFlowScore(61.5)).toBe('62')
    expect(formatFlowScore(0)).toBe('0')
    expect(formatFlowScore(99.4)).toBe('99')
  })
})

describe('flowScoreBarPercent', () => {
  it('0~100으로 자르고 값이 없으면 0', () => {
    expect(flowScoreBarPercent(null)).toBe(0)
    expect(flowScoreBarPercent(-5)).toBe(0)
    expect(flowScoreBarPercent(42.5)).toBe(42.5)
    expect(flowScoreBarPercent(130)).toBe(100)
  })
})

describe('hasAnyFlowScore', () => {
  it('후보가 하나라도 있으면 true, 전부 null이면 false', () => {
    expect(hasAnyFlowScore(EMPTY)).toBe(false)
    expect(hasAnyFlowScore({ ...EMPTY, investmentTrust: 33 })).toBe(true)
  })
})

describe('FLOW_SCORE_COLUMNS', () => {
  it('응답의 후보 5개와 1:1로 대응하고 외국인+기관이 첫 번째다', () => {
    expect(FLOW_SCORE_COLUMNS.map((column) => column.id)).toEqual([
      'smartMoney',
      'foreign',
      'institution',
      'pensionFund',
      'investmentTrust',
    ])
  })
})
