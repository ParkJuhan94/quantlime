import { Link } from 'react-router-dom'
import { AdminPageHeader } from '../../components/admin/AdminPageHeader'
import { AdminChannelList } from '../../components/admin/AdminChannelList'
import { useAdminTelegramChannelsQuery } from '../../hooks/queries/useAdminChannels'

export function AdminTelegramFeedPage() {
  const channelsQuery = useAdminTelegramChannelsQuery()

  return (
    <div className="flex flex-col gap-4">
      <AdminPageHeader
        title="텔레그램 수집"
        action={
          <Link
            to="/admin/jobs?tab=content"
            className="rounded-lg border border-gray-200 bg-white px-3 py-2 text-sm font-semibold text-gray-700 hover:bg-gray-50"
          >
            수집 작업 실행하기
          </Link>
        }
      >
        텔레그램 채널 글을 모아 채널과 날짜 단위로 AI 다이제스트를 만들어요.
      </AdminPageHeader>

      <AdminChannelList
        title="채널"
        channels={channelsQuery.data}
        isLoading={channelsQuery.isLoading}
        isError={channelsQuery.isError}
      />
    </div>
  )
}
