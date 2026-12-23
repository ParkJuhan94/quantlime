import type { UseQueryResult } from '@tanstack/react-query'
import { AdminPageHeader } from '../../components/admin/AdminPageHeader'
import { CoverageCard } from '../../components/admin/overview/CoverageCard'
import { DayTimeline } from '../../components/admin/overview/DayTimeline'
import { IssueList } from '../../components/admin/overview/IssueList'
import { useAdminCommunityStatus, useAdminContentStatus, useAdminScoreStatus } from '../../hooks/queries/useAdminStatus'
import { useBatchExecutions } from '../../hooks/queries/useBatchExecutions'
import {
  buildDayLanes,
  buildIssues,
  failedAreas,
  koreaNow,
  koreaNowText,
  overviewHeadline,
  STATUS_EXECUTION_LIMIT,
  type Area,
  type OverviewInput,
} from '../../utils/adminOverview'

// 다시 불러오기에 실패하면 지난 값이 남아 있어도 "확인 못 함"으로 본다 - 옛 값을 지금 상태처럼 보이지 않게
function toArea<T>({ data, isError }: UseQueryResult<T>): Area<T> {
  if (isError) return { state: 'error' }
  return data === undefined ? { state: 'loading' } : { state: 'ready', data }
}

export function AdminOverviewPage() {
  const scores = useAdminScoreStatus()
  const contents = useAdminContentStatus()
  const community = useAdminCommunityStatus()
  const executions = useBatchExecutions(STATUS_EXECUTION_LIMIT)
  const queries = [scores, contents, community, executions]

  const input: OverviewInput = {
    scores: toArea(scores),
    contents: toArea(contents),
    community: toArea(community),
    executions: toArea(executions),
  }
  // 화면의 "지금"은 마지막으로 확인한 시각이다. 아직 아무 답도 없으면 현재 시각을 쓴다
  const checkedAt = Math.max(...queries.map((query) => Math.max(query.dataUpdatedAt, query.errorUpdatedAt)))
  const now = koreaNow(checkedAt > 0 ? new Date(checkedAt) : new Date())
  const issues = buildIssues(input)
  const fetching = queries.some(({ isFetching }) => isFetching)

  return (
    <div className="flex flex-col gap-4">
      <AdminPageHeader
        title={overviewHeadline(input, issues.length)}
        action={
          <button
            type="button"
            onClick={() => queries.forEach((query) => void query.refetch())}
            disabled={fetching}
            className="rounded-lg border border-gray-200 bg-white px-3 py-1.5 text-xs font-semibold text-gray-700 hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-50"
          >
            {fetching ? '확인하는 중…' : '새로고침'}
          </button>
        }
      >
        {koreaNowText(now)} 기준 · 1분마다 새로 확인해요
      </AdminPageHeader>
      <div className="grid gap-4 lg:grid-cols-5">
        <IssueList
          issues={issues}
          failed={failedAreas(input)}
          loading={Object.values(input).some(({ state }) => state === 'loading')}
        />
        <CoverageCard scores={input.scores} contents={input.contents} />
      </div>
      <DayTimeline lanes={buildDayLanes(input, now)} nowMinutes={now.minutes} />
    </div>
  )
}
