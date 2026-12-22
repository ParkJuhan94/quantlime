import type { WatchlistStateResponse } from '../types/score'

export function isQuadrantChanged(state: WatchlistStateResponse): boolean {
  return state.quadrant != null && state.previousQuadrant != null && state.quadrant !== state.previousQuadrant
}
