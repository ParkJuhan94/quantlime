import { useQuery } from '@tanstack/react-query'
import { getDashboardScores, getScoreMap, getWatchlistStates } from '../../api/dashboard'
import type { RankingPeriodCode } from '../../api/market'
import { queryKeys } from '../queryKeys'

// enabled=false(스코어 탭이 아니거나 비구독)면 요청 자체를 보내지 않는다
// (useStockScoreQuery와 동일한 이유 - PremiumGate 참고).
export function useDashboardScoresQuery(
  watchlistOnly = true,
  limit = 10,
  scope: 'all' | 'domestic' | 'overseas' = 'all',
  enabled = true,
  period: RankingPeriodCode = 'realtime',
  quadrant?: string,
) {
  return useQuery({
    queryKey: queryKeys.dashboardScores(watchlistOnly, limit, scope, period, quadrant),
    queryFn: () => getDashboardScores(watchlistOnly, limit, scope, period, quadrant),
    staleTime: 60 * 1000,
    enabled,
  })
}

export function useScoreMapQuery(scope: 'domestic' | 'overseas', enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.scoreMap(scope),
    queryFn: () => getScoreMap(scope),
    staleTime: 60 * 1000,
    enabled,
  })
}

export function useWatchlistStatesQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.watchlistStates,
    queryFn: getWatchlistStates,
    staleTime: 60 * 1000,
    enabled,
  })
}
