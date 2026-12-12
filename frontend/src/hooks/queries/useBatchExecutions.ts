import { useQuery } from '@tanstack/react-query'
import { fetchBatchExecution, fetchBatchExecutions } from '../../api/admin'
import { isRunning, listPollInterval, POLL_RUNNING_MS } from '../../utils/batchExecution'
import { queryKeys } from '../queryKeys'

// 실행 중인 항목이 있으면 5초, 없으면 30초마다 다시 불러온다(새로 시작된 작업이 화면을 연 채로도 보이게)
export function useBatchExecutions(limit = 30) {
  return useQuery({
    queryKey: queryKeys.adminBatchExecutions(limit),
    queryFn: () => fetchBatchExecutions(limit),
    refetchInterval: (query) => listPollInterval(query.state.data ?? []),
  })
}

// 펼친 행의 Step 상세. 목록에는 Step이 없어서 펼칠 때만 단건으로 가져오고, 그 실행이 진행 중이면 같이 갱신한다
export function useBatchExecutionDetail(executionId: number, enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.adminBatchExecution(executionId),
    queryFn: () => fetchBatchExecution(executionId),
    enabled,
    refetchInterval: (query) => {
      const status = query.state.data?.status
      return status !== undefined && isRunning(status) ? POLL_RUNNING_MS : false
    },
  })
}
