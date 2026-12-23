import { Fragment, type ComponentType } from 'react'
import { useSearchParams } from 'react-router-dom'
import type { JobBatchState, JobPanelProps } from '../../components/admin/AdminJobPanel'
import { AdminPageHeader } from '../../components/admin/AdminPageHeader'
import { AdminState } from '../../components/admin/AdminState'
import {
  BacktestCrossPanel,
  BacktestDatasetPanel,
  BacktestStockPanel,
  BacktestUniversePanel,
} from '../../components/admin/jobs/BacktestJobPanels'
import {
  TelegramCleanupPanel,
  TelegramCollectPanel,
  TelegramDigestPanel,
  VideoCleanupPanel,
  VideoCollectPanel,
  VideoSummarizePanel,
  VideoTranscribePanel,
} from '../../components/admin/jobs/ContentJobPanels'
import {
  DomesticStockPanel,
  FlowScorePanel,
  OverseasStockPanel,
  PriceRepairPanel,
  PriceResettlePanel,
  RefreshPanel,
  RegularClosePanel,
  ScoreRebuildPanel,
  TradingBackfillPanel,
  TradingRefreshPanel,
} from '../../components/admin/jobs/DataJobPanels'
import { useBatchExecutions } from '../../hooks/queries/useBatchExecutions'
import { useMediaQuery } from '../../hooks/useMediaQuery'
import {
  ADMIN_JOB_TABS,
  ADMIN_JOBS,
  findConflict,
  lastRunText,
  recentRuns,
  runTone,
  todayInKorea,
  type AdminJob,
  type AdminJobId,
} from '../../utils/adminJobs'

const PANELS: Record<AdminJobId, ComponentType<JobPanelProps>> = {
  'stock-domestic': DomesticStockPanel,
  'stock-overseas': OverseasStockPanel,
  'price-resettle': PriceResettlePanel,
  'price-repair': PriceRepairPanel,
  'regular-close': RegularClosePanel,
  refresh: RefreshPanel,
  'score-rebuild': ScoreRebuildPanel,
  'trading-refresh': TradingRefreshPanel,
  'trading-backfill': TradingBackfillPanel,
  'flow-score': FlowScorePanel,
  'video-collect': VideoCollectPanel,
  'video-transcribe': VideoTranscribePanel,
  'video-summarize': VideoSummarizePanel,
  'video-cleanup': VideoCleanupPanel,
  'telegram-collect': TelegramCollectPanel,
  'telegram-digest': TelegramDigestPanel,
  'telegram-cleanup': TelegramCleanupPanel,
  'backtest-dataset': BacktestDatasetPanel,
  'backtest-stock': BacktestStockPanel,
  'backtest-universe': BacktestUniversePanel,
  'backtest-cross': BacktestCrossPanel,
}

// 서버가 한 번에 주는 최대치. 매일 도는 배치가 있어 적게 받으면 가끔 돌리는 작업의 기록이 밀려난다
const EXECUTION_LIMIT = 50
const PANEL_RUN_COUNT = 3

export function AdminJobsPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  // 표와 패널을 나란히 놓을 폭이 안 되면 표만 보이다가, 작업을 고르면 패널로 바뀐다
  const isWide = useMediaQuery('(min-width: 1280px)')
  const { data: executions, isError } = useBatchExecutions(EXECUTION_LIMIT)

  const requested = ADMIN_JOBS.find((job) => job.id === searchParams.get('job'))
  const tab = requested?.tab ?? ADMIN_JOB_TABS.find((item) => item.value === searchParams.get('tab'))?.value ?? 'data'
  const jobs: AdminJob[] = ADMIN_JOBS.filter((job) => job.tab === tab)
  const selectedId = requested?.id ?? (isWide ? jobs[0].id : null)
  const showTable = isWide || selectedId === null
  const today = todayInKorea()

  function selectJob(id: string) {
    // 좁은 화면에서는 화면이 통째로 바뀌므로 뒤로 가기로 표에 돌아올 수 있게 기록을 남긴다
    setSearchParams({ job: id }, { replace: isWide })
    if (!isWide) window.scrollTo(0, 0)
  }

  function batchState({ jobName }: AdminJob): JobBatchState | null {
    if (!jobName) return null
    const list = executions ?? []
    return {
      loaded: executions !== undefined && !isError,
      conflict: findConflict(jobName, list),
      runs: recentRuns(jobName, list, PANEL_RUN_COUNT),
    }
  }

  function lastRun({ jobName }: AdminJob) {
    if (!jobName) return <AdminState tone="none">기록 안 남음</AdminState>
    if (!executions) return <AdminState tone="none">{isError ? '확인 못 함' : '확인 중'}</AdminState>
    const [latest] = recentRuns(jobName, executions, 1)
    if (!latest) return <AdminState tone="none">최근 기록 없음</AdminState>
    return <AdminState tone={runTone(latest.status)}>{lastRunText(latest, today)}</AdminState>
  }

  return (
    <div className="flex flex-col gap-4">
      <AdminPageHeader
        title="작업 실행"
        action={
          <div role="group" aria-label="작업 종류" className="flex gap-1 rounded-xl bg-gray-200 p-1">
            {ADMIN_JOB_TABS.map((item) => (
              <button
                key={item.value}
                type="button"
                aria-pressed={tab === item.value}
                onClick={() => setSearchParams({ tab: item.value }, { replace: true })}
                className={`rounded-lg px-3.5 py-1.5 text-sm font-semibold transition ${
                  tab === item.value ? 'bg-white text-gray-900' : 'text-gray-600 hover:text-gray-900'
                }`}
              >
                {item.label}
              </button>
            ))}
          </div>
        }
      >
        작업을 고르면 조건을 정하고 실행할 수 있어요.
      </AdminPageHeader>

      {isError && (
        <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
          실행 기록을 불러오지 못했어요. 겹치는 작업이 있으면 서버가 시작을 거절해요.
        </p>
      )}

      <div className="flex items-start gap-4">
        {showTable && (
          <section className="min-w-0 flex-1 overflow-hidden rounded-2xl border border-gray-100 bg-white">
            <table className="w-full text-left text-sm">
              <thead className="text-xs text-gray-500">
                <tr>
                  <th scope="col" className="py-3 pl-5 pr-4 font-semibold">
                    작업
                  </th>
                  <th scope="col" className="hidden py-3 pr-4 font-semibold sm:table-cell">
                    걸리는 시간
                  </th>
                  <th scope="col" className="py-3 pr-4 font-semibold">
                    마지막 실행
                  </th>
                </tr>
              </thead>
              <tbody>
                {jobs.map((job, index) => (
                  <Fragment key={job.id}>
                    {job.group !== jobs[index - 1]?.group && (
                      <tr>
                        <th
                          colSpan={3}
                          scope="colgroup"
                          className="border-y border-gray-100 bg-gray-50 px-5 py-1.5 text-xs font-semibold text-gray-600"
                        >
                          {job.group}
                        </th>
                      </tr>
                    )}
                    {/* 줄 어디를 눌러도 고를 수 있다. 키보드는 안쪽 버튼을 쓰고 그 클릭이 줄로 올라온다 */}
                    <tr
                      onClick={() => selectJob(job.id)}
                      className={`cursor-pointer ${job.id === selectedId ? 'bg-gray-100' : 'hover:bg-gray-50'}`}
                    >
                      <td className="py-2.5 pl-5 pr-4">
                        <button
                          type="button"
                          aria-current={job.id === selectedId ? 'true' : undefined}
                          className="text-left font-semibold text-gray-900"
                        >
                          {job.name}
                        </button>
                        <p className="text-xs text-gray-500">{job.summary}</p>
                      </td>
                      <td className="hidden whitespace-nowrap pr-4 text-gray-600 sm:table-cell">
                        {job.duration ?? '-'}
                      </td>
                      <td className="whitespace-nowrap pr-4">{lastRun(job)}</td>
                    </tr>
                  </Fragment>
                ))}
              </tbody>
            </table>
          </section>
        )}

        <div
          hidden={selectedId === null}
          className="min-w-0 flex-1 xl:sticky xl:top-6 xl:max-h-[calc(100dvh-3rem)] xl:w-[360px] xl:flex-none xl:overflow-y-auto"
        >
          {!isWide && (
            <button
              type="button"
              onClick={() => setSearchParams({ tab }, { replace: true })}
              className="mb-3 rounded-lg border border-gray-200 bg-white px-3 py-1.5 text-xs font-semibold text-gray-700 hover:bg-gray-50"
            >
              작업 목록으로
            </button>
          )}
          {/* 다른 작업을 보다 와도 입력값과 실행 결과가 남도록 전부 그려 두고 고른 것만 보인다 */}
          {ADMIN_JOBS.map((job) => {
            const Panel = PANELS[job.id]
            return (
              <div key={job.id} hidden={job.id !== selectedId}>
                <Panel job={job} batch={batchState(job)} />
              </div>
            )
          })}
        </div>
      </div>
    </div>
  )
}
