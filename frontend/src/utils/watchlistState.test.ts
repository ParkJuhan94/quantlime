import { describe, expect, it } from 'vitest'
import { isQuadrantChanged, sortChangedFirst } from './watchlistState'

function state(stockCode: string, quadrant: string | null, previousQuadrant: string | null) {
  return { stockCode, stockName: stockCode, trendScore: null, meanReversionScore: null, quadrant, previousQuadrant }
}

describe('watchlistState', () => {
  it('두 상태가 모두 있고 서로 다를 때만 바뀐 것으로 본다', () => {
    expect(isQuadrantChanged(state('a', '추세 연장·과열', '낙폭과대·위험'))).toBe(true)
    expect(isQuadrantChanged(state('b', '추세 연장·과열', '추세 연장·과열'))).toBe(false)
    expect(isQuadrantChanged(state('c', '추세 연장·과열', null))).toBe(false)
    expect(isQuadrantChanged(state('d', null, '낙폭과대·위험'))).toBe(false)
  })

  it('바뀐 종목을 앞에 두고 나머지 순서는 유지한다', () => {
    const sorted = sortChangedFirst([state('a', 'x', 'x'), state('b', 'x', 'y'), state('c', 'x', 'x')])

    expect(sorted.map((s) => s.stockCode)).toEqual(['b', 'a', 'c'])
  })
})
