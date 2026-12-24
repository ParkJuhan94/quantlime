import type { ScoreRankingResponse } from '../types/score'

/** 나눠 받은 순위를 한 목록으로 잇는다. 받는 사이에 순위가 다시 계산되면 같은 종목이 두 묶음에 올 수 있어 먼저 온 것만 남긴다. */
export function mergeRankingPages(pages: ScoreRankingResponse[][]): ScoreRankingResponse[] {
  const seen = new Set<string>()
  return pages.flat().filter(({ stockCode }) => {
    if (seen.has(stockCode)) return false
    seen.add(stockCode)
    return true
  })
}
