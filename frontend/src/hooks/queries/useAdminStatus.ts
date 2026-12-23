import { useQuery } from '@tanstack/react-query'
import { fetchAdminCommunityStatus, fetchAdminContentStatus, fetchAdminScoreStatus } from '../../api/admin'
import { queryKeys } from '../queryKeys'

const REFRESH_MS = 60_000

export function useAdminScoreStatus() {
  return useQuery({
    queryKey: queryKeys.adminStatus('scores'),
    queryFn: fetchAdminScoreStatus,
    refetchInterval: REFRESH_MS,
  })
}

export function useAdminContentStatus() {
  return useQuery({
    queryKey: queryKeys.adminStatus('contents'),
    queryFn: fetchAdminContentStatus,
    refetchInterval: REFRESH_MS,
  })
}

export function useAdminCommunityStatus() {
  return useQuery({
    queryKey: queryKeys.adminStatus('community'),
    queryFn: fetchAdminCommunityStatus,
    refetchInterval: REFRESH_MS,
  })
}
