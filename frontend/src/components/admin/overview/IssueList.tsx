import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { restartBatchExecution } from '../../../api/admin'
import { queryKeys } from '../../../hooks/queryKeys'
import type { BatchExecution } from '../../../types/admin'
import { describeAdminError } from '../../../utils/adminError'
import type { OverviewIssue } from '../../../utils/adminOverview'
import { jobLabel } from '../../../utils/batchExecution'
import { ConfirmDialog } from '../../common/ConfirmDialog'
import { AdminState } from '../AdminState'

const LINE_BUTTON =
  'shrink-0 rounded-lg border border-gray-200 px-3 py-1.5 text-xs font-semibold text-gray-700 hover:bg-gray-50'
const PRIMARY_BUTTON =
  'shrink-0 rounded-lg bg-primary px-3 py-1.5 text-xs font-semibold text-on-primary hover:bg-primary-hover disabled:cursor-not-allowed disabled:bg-gray-100 disabled:text-gray-400'

interface IssueListProps {
  issues: OverviewIssue[]
  // 불러오지 못한 영역 이름들
  failed: string[]
  loading: boolean
}

export function IssueList({ issues, failed, loading }: IssueListProps) {
  const queryClient = useQueryClient()
  const [target, setTarget] = useState<BatchExecution | null>(null)
  const restart = useMutation({
    mutationFn: (executionId: number) => restartBatchExecution(executionId),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: queryKeys.adminBatchExecutionsAll }),
  })

  function confirmRestart() {
    if (target) restart.mutate(target.executionId)
    setTarget(null)
  }

  return (
    <section className="rounded-2xl border border-gray-100 bg-white p-5 lg:col-span-3">
      <h2 className="mb-1 text-sm font-bold text-gray-900">확인할 일</h2>
      <div aria-live="polite" className="empty:hidden">
        {restart.isSuccess && (
          <p className="my-2 break-words rounded-lg bg-gray-50 px-3 py-2 text-sm text-gray-700">{restart.data}</p>
        )}
        {restart.isError && (
          <p role="alert" className="my-2 break-words rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
            {describeAdminError(restart.error)}
          </p>
        )}
      </div>
      <ul className="divide-y divide-gray-100">
        {issues.map((issue) => (
          <li key={issue.id} className="flex flex-wrap items-center gap-x-4 gap-y-1 py-3 sm:flex-nowrap">
            <span className="w-full shrink-0 sm:w-20">
              <AdminState tone={issue.tone}>{issue.tag}</AdminState>
            </span>
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold text-gray-900">{issue.text}</p>
              <p className="text-xs text-gray-500">{issue.detail}</p>
            </div>
            <IssueAction action={issue.action} restarting={restart.isPending} onRestart={setTarget} />
          </li>
        ))}
        {failed.map((area) => (
          <li key={area} className="flex flex-wrap items-center gap-x-4 gap-y-1 py-3 sm:flex-nowrap">
            <span className="w-full shrink-0 sm:w-20">
              <AdminState tone="none">확인 못 함</AdminState>
            </span>
            <p className="min-w-0 flex-1 text-sm text-gray-700">{area} 상태를 불러오지 못했어요</p>
          </li>
        ))}
      </ul>
      {issues.length === 0 && failed.length === 0 && (
        <p className="py-3 text-sm text-gray-500">{loading ? '확인하고 있어요' : '지금 확인할 일이 없어요'}</p>
      )}
      <ConfirmDialog
        open={target !== null}
        title="이어서 실행할까요?"
        description={
          target
            ? `${jobLabel(target.jobName)} #${target.executionId}을 같은 조건으로 이어서 실행해요. 이미 끝난 단계는 건너뛰고 끊긴 지점부터 계속해요.`
            : ''
        }
        confirmLabel="이어서 실행"
        onConfirm={confirmRestart}
        onCancel={() => setTarget(null)}
      />
    </section>
  )
}

interface IssueActionProps {
  action: OverviewIssue['action']
  restarting: boolean
  onRestart: (execution: BatchExecution) => void
}

function IssueAction({ action, restarting, onRestart }: IssueActionProps) {
  if (!action) return null
  if ('to' in action) {
    return (
      <Link to={action.to} className={LINE_BUTTON}>
        {action.label}
      </Link>
    )
  }
  return (
    <button type="button" disabled={restarting} onClick={() => onRestart(action.restart)} className={PRIMARY_BUTTON}>
      {action.label}
    </button>
  )
}
