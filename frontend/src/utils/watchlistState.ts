import type { WatchlistStateResponse } from '../types/score'

export function isQuadrantChanged(state: WatchlistStateResponse): boolean {
  return state.quadrant != null && state.previousQuadrant != null && state.quadrant !== state.previousQuadrant
}

// 상태가 바뀐 종목을 앞으로 - 그 안에서의 순서는 관심종목 순서 그대로다(sort는 안정 정렬).
export function sortChangedFirst(states: WatchlistStateResponse[]): WatchlistStateResponse[] {
  return [...states].sort((a, b) => Number(isQuadrantChanged(b)) - Number(isQuadrantChanged(a)))
}
