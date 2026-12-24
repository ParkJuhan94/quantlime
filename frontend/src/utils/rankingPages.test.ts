import { describe, expect, it } from 'vitest'
import type { ScoreRankingResponse } from '../types/score'
import { mergeRankingPages } from './rankingPages'

const item = (stockCode: string, compositeScore = 50) => ({ stockCode, compositeScore }) as ScoreRankingResponse

describe('mergeRankingPages', () => {
  it('받은 순서대로 잇는다', () => {
    expect(mergeRankingPages([[item('A'), item('B')], [item('C')]]).map(({ stockCode }) => stockCode)).toEqual([
      'A',
      'B',
      'C',
    ])
  })

  it('두 묶음에 같은 종목이 오면 먼저 온 자리와 값을 남긴다', () => {
    const merged = mergeRankingPages([
      [item('A'), item('B', 60), item('D')],
      [item('B', 40), item('C')],
    ])
    expect(merged.map(({ stockCode }) => stockCode)).toEqual(['A', 'B', 'D', 'C'])
    expect(merged[1].compositeScore).toBe(60)
  })
})
