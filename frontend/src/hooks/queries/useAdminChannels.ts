import { useQuery } from '@tanstack/react-query'
import { getTelegramChannels } from '../../api/admin'
import { queryKeys } from '../queryKeys'

export function useAdminTelegramChannelsQuery() {
  return useQuery({ queryKey: queryKeys.adminTelegramChannels, queryFn: getTelegramChannels })
}
