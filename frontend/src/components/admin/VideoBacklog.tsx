import { useAdminVideoBacklogQuery } from '../../hooks/queries/useAdminChannels'
import { useAdminContentStatus } from '../../hooks/queries/useAdminStatus'
import type { AdminBacklogVideo } from '../../types/admin'
import type { AdminTone } from '../../utils/adminJobs'
import { formatRelativeTime } from '../../utils/relativeTime'
import { AdminState } from './AdminState'

// 백엔드 VideoBacklogService.MAX_VIDEOS와 같은 값
const MAX_VIDEOS = 50

function stateOf({ status, overdue, collectedAt }: AdminBacklogVideo): { tone: AdminTone; text: string } {
  if (status === 'FAILED') return { tone: 'bad', text: '실패' }
  if (status === 'TRANSCRIBED') return { tone: 'none', text: '요약 대기' }
  return { tone: overdue ? 'warn' : 'none', text: `자막 대기 · 수집 ${formatRelativeTime(collectedAt)} 전` }
}

// 영상 처리 단계별 건수. 건수는 운영 상태 화면, 메뉴와 같은 조회를 쓴다
export function VideoPipeline() {
  const { data, isError } = useAdminContentStatus()
  const video = isError ? undefined : data?.video
  const stages = [
    {
      label: '자막 대기',
      value: video?.waitingTranscript,
      note: video && video.overdueTranscript > 0 ? `24시간 넘음 ${video.overdueTranscript} (실패 포함)` : null,
    },
    { label: '요약 대기', value: video?.waitingSummary, note: null },
    { label: '실패', value: video?.failed, note: null },
  ]
  return (
    <section className="rounded-2xl border border-gray-100 bg-white p-5">
      <h2 className="mb-3 text-sm font-bold text-gray-900">처리 상황</h2>
      {isError && (
        <p role="alert" className="mb-3 text-sm text-red-600">
          처리 상황을 불러오지 못했어요.
        </p>
      )}
      <dl className="grid grid-cols-3 divide-x divide-gray-200">
        {stages.map(({ label, value, note }) => (
          <div key={label} className="px-3 first:pl-0 sm:px-5">
            <dt className="text-xs font-semibold text-gray-600">{label}</dt>
            <dd className="my-0.5 text-xl font-bold tabular-nums text-gray-900">{value ?? '-'}</dd>
            {note && <dd className="break-keep text-xs font-semibold text-amber-700">{note}</dd>}
          </div>
        ))}
      </dl>
      <p className="mt-4 border-t border-gray-100 pt-4 text-sm text-gray-600">
        운영 서버는 유튜브가 막아 자막을 직접 받지 못해요. 로컬에서 자막을 모은 뒤{' '}
        <code className="break-all rounded bg-gray-100 px-1 py-0.5 text-xs text-gray-700">
          scripts/sync-transcripts-to-prod.sh
        </code>
        를 실행하면 운영으로 올라가요.
      </p>
    </section>
  )
}

export function VideoBacklogList() {
  const { data: videos, isLoading, isError } = useAdminVideoBacklogQuery()
  return (
    <section className="rounded-2xl border border-gray-100 bg-white p-5">
      <h2 className="mb-1 text-sm font-bold text-gray-900">밀린 영상</h2>
      {isLoading && <p className="py-6 text-center text-sm text-gray-500">불러오는 중…</p>}
      {isError && (
        <p role="alert" className="py-6 text-center text-sm text-red-600">
          밀린 영상을 불러오지 못했어요.
        </p>
      )}
      {!isError && videos?.length === 0 && (
        <p className="py-6 text-center text-sm text-gray-500">밀린 영상이 없어요.</p>
      )}
      {!isError && videos && videos.length > 0 && (
        <ul className="divide-y divide-gray-100">
          {videos.map((video) => {
            const { tone, text } = stateOf(video)
            return (
              <li key={video.videoId} className="flex flex-wrap items-center gap-x-4 gap-y-1.5 py-3 sm:flex-nowrap">
                <div className="w-full min-w-0 sm:w-auto sm:flex-1">
                  <p className="truncate text-sm font-semibold text-gray-900" title={video.title}>
                    {video.title}
                  </p>
                  <p className="line-clamp-2 break-words text-xs text-gray-500">
                    {video.channelName}
                    {video.failReason && ` · ${video.failReason}`}
                  </p>
                </div>
                <span className="flex-1 sm:w-44 sm:flex-none">
                  <AdminState tone={tone}>{text}</AdminState>
                </span>
                <a
                  href={`https://www.youtube.com/watch?v=${video.externalVideoId}`}
                  target="_blank"
                  rel="noreferrer"
                  aria-label={`${video.title} 유튜브에서 보기`}
                  className="shrink-0 rounded-lg border border-gray-200 px-3 py-1.5 text-xs font-semibold text-gray-700 hover:bg-gray-50"
                >
                  유튜브 보기
                </a>
              </li>
            )
          })}
        </ul>
      )}
      {!isError && videos && videos.length >= MAX_VIDEOS && (
        <p className="pt-2 text-xs text-gray-500">최근에 수집한 {MAX_VIDEOS}건만 보여드려요.</p>
      )}
    </section>
  )
}
