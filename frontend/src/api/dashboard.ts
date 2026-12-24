import { apiClient } from './client'
import type { ScoreMapResponse, ScoreRankingResponse, WatchlistStateResponse } from '../types/score'
import type { RankingPeriodCode } from './market'

export async function getDashboardScores(
  watchlistOnly = true,
  limit = 10,
  scope: 'all' | 'domestic' | 'overseas' = 'all',
  period: RankingPeriodCode = 'realtime',
  quadrant?: string,
  page = 0,
): Promise<ScoreRankingResponse[]> {
  const { data } = await apiClient.get<ScoreRankingResponse[]>('/api/dashboard/scores', {
    params: { watchlistOnly, limit, scope, period, quadrant, page },
  })
  return data
}

export async function getScoreMap(scope: 'domestic' | 'overseas'): Promise<ScoreMapResponse> {
  const { data } = await apiClient.get<ScoreMapResponse>('/api/dashboard/score-map', { params: { scope } })
  return data
}

export async function getWatchlistStates(): Promise<WatchlistStateResponse[]> {
  const { data } = await apiClient.get<WatchlistStateResponse[]>('/api/dashboard/watchlist-states')
  return data
}
