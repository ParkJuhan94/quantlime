import { useQuery } from '@tanstack/react-query'
import { getTelegramChannels, getVideoBacklog, getVideoChannels } from '../../api/admin'
import { queryKeys } from '../queryKeys'

export function useAdminVideoChannelsQuery() {
  return useQuery({ queryKey: queryKeys.adminVideoChannels, queryFn: getVideoChannels })
}

export function useAdminVideoBacklogQuery() {
  return useQuery({ queryKey: queryKeys.adminVideoBacklog, queryFn: getVideoBacklog, refetchInterval: 60_000 })
}

export function useAdminTelegramChannelsQuery() {
  return useQuery({ queryKey: queryKeys.adminTelegramChannels, queryFn: getTelegramChannels })
}
