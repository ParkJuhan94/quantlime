import { useState } from 'react'
import { Link } from 'react-router-dom'
import { initializeVelocity } from '../../api/admin'
import { AdminPageHeader } from '../../components/admin/AdminPageHeader'
import { AdminChannelList } from '../../components/admin/AdminChannelList'
import { VideoBacklogList, VideoPipeline } from '../../components/admin/VideoBacklog'
import { useAdminVideoChannelsQuery } from '../../hooks/queries/useAdminChannels'
import { describeAdminError } from '../../utils/adminError'

// 채널 한 줄의 "조회 속도 다시 계산" - 최근 30개 업로드의 views/hours 중앙값을 다시 계산해 저장한다.
function VelocityButton({ channelId, onDone }: { channelId: number; onDone: () => void }) {
  const [state, setState] = useState<{ kind: 'idle' | 'running' } | { kind: 'done' | 'error'; text: string }>({
    kind: 'idle',
  })

  async function handleClick() {
    setState({ kind: 'running' })
    try {
      const velocity = await initializeVelocity(channelId)
      setState({ kind: 'done', text: `시간당 ${velocity}회로 저장했어요` })
      onDone()
    } catch (error) {
      setState({ kind: 'error', text: describeAdminError(error) })
    }
  }

  return (
    <div className="flex items-center gap-2">
      {(state.kind === 'done' || state.kind === 'error') && (
        <span className={`text-xs ${state.kind === 'error' ? 'text-red-600' : 'text-gray-500'}`}>{state.text}</span>
      )}
      <button
        type="button"
        onClick={() => void handleClick()}
        disabled={state.kind === 'running'}
        className="rounded-lg border border-gray-200 px-3 py-1.5 text-xs font-semibold text-gray-700 hover:bg-gray-50 disabled:opacity-50"
      >
        {state.kind === 'running' ? '계산 중…' : '조회 속도 다시 계산'}
      </button>
    </div>
  )
}

export function AdminVideoFeedPage() {
  const channelsQuery = useAdminVideoChannelsQuery()
  const refreshChannels = () => void channelsQuery.refetch()

  return (
    <div className="flex flex-col gap-4">
      <AdminPageHeader
        title="영상 수집"
        action={
          <Link
            to="/admin/jobs?tab=content"
            className="rounded-lg border border-gray-200 bg-white px-3 py-2 text-sm font-semibold text-gray-700 hover:bg-gray-50"
          >
            수집 작업 실행하기
          </Link>
        }
      >
        유튜브 채널의 새 영상을 모아 자막과 AI 요약까지 처리해요.
      </AdminPageHeader>

      <VideoPipeline />
      <VideoBacklogList />
      <AdminChannelList
        title="채널"
        channels={channelsQuery.data}
        isLoading={channelsQuery.isLoading}
        isError={channelsQuery.isError}
        renderAction={(channel) => <VelocityButton channelId={channel.channelId} onDone={refreshChannels} />}
      />
    </div>
  )
}
