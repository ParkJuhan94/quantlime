import { useState } from 'react'
import { Link } from 'react-router-dom'
import { initializeVelocity } from '../../api/admin'
import { AdminPageHeader } from '../../components/admin/AdminPageHeader'
import { AdminChannelList } from '../../components/admin/AdminChannelList'
import { useAdminVideoChannelsQuery } from '../../hooks/queries/useAdminChannels'
import { describeAdminError } from '../../utils/adminError'

// 채널 한 줄의 "속도 초기화" - 최근 30개 업로드의 views/hours 중앙값을 다시 계산해 저장한다.
function VelocityButton({ channelId, onDone }: { channelId: number; onDone: () => void }) {
  const [state, setState] = useState<{ kind: 'idle' | 'running' } | { kind: 'done' | 'error'; text: string }>({
    kind: 'idle',
  })

  async function handleClick() {
    setState({ kind: 'running' })
    try {
      const velocity = await initializeVelocity(channelId)
      setState({ kind: 'done', text: `중앙값 ${velocity}` })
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
        {state.kind === 'running' ? '계산 중…' : '속도 초기화'}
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
        유튜브 채널의 새 영상을 모아 자막과 AI 요약까지 처리합니다.
      </AdminPageHeader>

      <AdminChannelList
        title="채널"
        channels={channelsQuery.data}
        isLoading={channelsQuery.isLoading}
        isError={channelsQuery.isError}
        renderAction={(channel) => <VelocityButton channelId={channel.channelId} onDone={refreshChannels} />}
      />

      <p className="rounded-xl bg-white px-4 py-3 text-sm text-gray-500">
        자막 수동 임포트는 화면에 두지 않았어요. 운영 서버 IP를 유튜브가 막아 자막을 직접 못 가져올 때는, 로컬에서{' '}
        <code className="rounded bg-gray-100 px-1 py-0.5 text-xs text-gray-700">
          scripts/sync-transcripts-to-prod.sh
        </code>
        를 실행해 로컬에 수집한 자막을 운영으로 올리세요.
      </p>
    </div>
  )
}
