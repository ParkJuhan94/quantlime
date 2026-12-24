import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { getExpertOpinionDay } from '../../api/expertOpinion'
import { isNotFoundStatus } from '../../api/errors'
import { queryKeys } from '../queryKeys'

export function useExpertOpinionDayQuery(date?: string) {
  return useQuery({
    queryKey: queryKeys.expertOpinionDay(date),
    queryFn: () => getExpertOpinionDay(date),
    staleTime: 60_000,
    // 날짜를 넘길 때 화면이 비었다가 다시 차지 않게 한다
    placeholderData: keepPreviousData,
    retry: (failureCount, error) => !isNotFoundStatus(error) && failureCount < 2,
  })
}
