import { useQueryClient } from '@tanstack/react-query'
import type { ComponentProps } from 'react'
import { Link } from 'react-router-dom'
import { queryKeys } from '../../hooks/queryKeys'
import type { BatchExecution } from '../../types/admin'
import { runTone, type AdminJob } from '../../utils/adminJobs'
import { formatDateTime, formatDuration, jobLabel, statusLabel } from '../../utils/batchExecution'
import { AdminActionCard } from './AdminActionCard'
import { AdminState } from './AdminState'

// 이 작업과 관련된 배치 실행 상태
export interface JobBatchState {
  loaded: boolean
  // 돌고 있어서 이 작업을 시작할 수 없게 막는 실행
  conflict: BatchExecution | null
  runs: BatchExecution[]
}

export interface JobPanelProps {
  job: AdminJob
  // 배치가 아닌 작업은 null
  batch: JobBatchState | null
}

type AdminJobPanelProps<T> = JobPanelProps &
  Omit<ComponentProps<typeof AdminActionCard<T>>, 'title' | 'variant' | 'footer'> & {
    // 실행 전에 알아야 할 것(대상, 영향, 이어지는 작업 등)
    facts?: [label: string, text: string][]
    // 배치 작업이지만 지금 입력으로는 배치를 거치지 않을 때(종목 하나만 처리) false
    viaBatch?: boolean
  }

function PastRuns({ runs }: { runs: BatchExecution[] }) {
  return (
    <div className="mt-5">
      <h3 className="mb-1 text-xs font-semibold text-gray-500">지난 실행</h3>
      <ul>
        {runs.map((past) => (
          <li key={past.executionId}>
            <Link
              to={`/admin/batch?execution=${past.executionId}`}
              className="-mx-2 grid grid-cols-3 rounded-lg px-2 py-1.5 text-xs text-gray-600 hover:bg-gray-50"
            >
              <span>{formatDateTime(past.startTime ?? past.createTime).slice(0, 11)}</span>
              <span className="text-center">{formatDuration(past.startTime, past.endTime)}</span>
              <span className="text-right">
                <AdminState tone={runTone(past.status)}>{statusLabel(past.status)}</AdminState>
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </div>
  )
}

// 작업 실행 화면의 옆 패널. 실행과 확인 창은 AdminActionCard가 맡고, 여기서는 배치 상태와 지난 실행을 더한다.
export function AdminJobPanel<T>({
  job,
  batch,
  facts,
  viaBatch = true,
  disabled,
  run,
  children,
  ...card
}: AdminJobPanelProps<T>) {
  const queryClient = useQueryClient()
  const conflict = viaBatch ? (batch?.conflict ?? null) : null

  async function runAndRefresh() {
    try {
      return await run()
    } finally {
      // 방금 시작한 실행이 표와 지난 실행에 바로 보이게 한다
      if (batch) void queryClient.invalidateQueries({ queryKey: queryKeys.adminBatchExecutionsAll })
    }
  }

  return (
    <AdminActionCard
      {...card}
      variant="panel"
      title={job.name}
      disabled={disabled || conflict !== null}
      run={runAndRefresh}
      footer={batch && batch.runs.length > 0 && <PastRuns runs={batch.runs} />}
    >
      {children}
      {facts && (
        <dl className="flex flex-col gap-2 border-y border-gray-100 py-4 text-sm">
          {facts.map(([label, text]) => (
            <div key={label} className="flex gap-3">
              <dt className="w-20 shrink-0 text-gray-500">{label}</dt>
              <dd className="min-w-0 break-words text-gray-900">{text}</dd>
            </div>
          ))}
        </dl>
      )}
      {viaBatch && batch?.loaded && (
        <p>
          {conflict ? (
            <AdminState tone="run">{jobLabel(conflict.jobName)} 실행 중이라 끝난 뒤에 시작할 수 있어요</AdminState>
          ) : disabled ? (
            // 버튼이 잠긴 이유가 입력값인데 "바로 시작할 수 있다"고 하면 안 된다
            <AdminState tone="none">위 값을 채우면 시작할 수 있어요</AdminState>
          ) : (
            <AdminState tone="ok">겹치는 배치가 없어 바로 시작할 수 있어요</AdminState>
          )}
        </p>
      )}
    </AdminActionCard>
  )
}
