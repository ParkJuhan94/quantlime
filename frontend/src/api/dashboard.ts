import { apiClient } from './client'
import type { ScoreRankingResponse, WatchlistStateResponse } from '../types/score'
import type { RankingPeriodCode } from './market'

export async function getDashboardScores(
  watchlistOnly = true,
  limit = 10,
  scope: 'all' | 'domestic' | 'overseas' = 'all',
  period: RankingPeriodCode = 'realtime',
): Promise<ScoreRankingResponse[]> {
  const { data } = await apiClient.get<ScoreRankingResponse[]>('/api/dashboard/scores', {
    params: { watchlistOnly, limit, scope, period },
  })
  return data
}

export async function getWatchlistStates(scope: 'domestic' | 'overseas'): Promise<WatchlistStateResponse[]> {
  const { data } = await apiClient.get<WatchlistStateResponse[]>('/api/dashboard/watchlist-states', {
    params: { scope },
  })
  return data
}
