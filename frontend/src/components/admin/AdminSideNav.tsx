import { Link, NavLink } from 'react-router-dom'
import { useAdminCommunityStatus, useAdminContentStatus } from '../../hooks/queries/useAdminStatus'
import { useBatchExecutions } from '../../hooks/queries/useBatchExecutions'
import { useTheme } from '../../hooks/useTheme'
import { menuBadges, STATUS_EXECUTION_LIMIT } from '../../utils/adminOverview'

// 관리 기능이 늘어나면 그룹과 항목만 추가한다.
const ADMIN_MENU_GROUPS = [
  {
    title: '운영',
    menus: [
      { to: '/admin', label: '운영 상태' },
      { to: '/admin/jobs', label: '작업 실행' },
      { to: '/admin/batch', label: '실행 이력' },
    ],
  },
  {
    title: '콘텐츠',
    menus: [
      { to: '/admin/video-feed', label: '영상 수집' },
      { to: '/admin/telegram-feed', label: '텔레그램 수집' },
    ],
  },
  {
    title: '커뮤니티',
    menus: [
      { to: '/admin/notices', label: '공지 관리' },
      { to: '/admin/notifications', label: '알림 발송' },
      { to: '/admin/moderation', label: '신고 관리' },
    ],
  },
  {
    title: '결제',
    menus: [{ to: '/admin/payments', label: '결제·환불' }],
  },
]

const THEMES = [
  { value: 'light', label: '라이트' },
  { value: 'dark', label: '다크' },
] as const

// 선택된 메뉴는 글자색이 아니라 배경색으로 표시한다(frontend/CLAUDE.md 디자인 규칙).
function menuClass({ isActive }: { isActive: boolean }) {
  return `flex items-center justify-between gap-2 rounded-lg px-3 py-2 text-sm font-semibold transition ${
    isActive ? 'bg-gray-100 text-gray-900' : 'text-gray-600 hover:bg-gray-50 hover:text-gray-900'
  }`
}

// 메뉴 목록과 그 아래 화면 모드·돌아가기. 넓은 화면의 고정 메뉴와 좁은 화면의 서랍이 함께 쓴다.
export function AdminSideNav({ onNavigate }: { onNavigate?: () => void }) {
  const { theme, toggleTheme } = useTheme()
  // 못 불러온 영역은 배지를 비운다 - 0건이라는 뜻이 아니며, 실패 안내는 운영 상태 화면이 맡는다
  const badges = menuBadges({
    executions: useBatchExecutions(STATUS_EXECUTION_LIMIT).data,
    contents: useAdminContentStatus().data,
    community: useAdminCommunityStatus().data,
  })

  return (
    <>
      <nav aria-label="관리자 메뉴" className="flex min-h-0 flex-1 flex-col gap-4 overflow-y-auto">
        {ADMIN_MENU_GROUPS.map((group) => (
          <div key={group.title} className="flex flex-col gap-0.5">
            <span className="px-3 pb-1 text-xs font-semibold text-gray-500">{group.title}</span>
            {group.menus.map((menu) => (
              <NavLink key={menu.to} to={menu.to} end={menu.to === '/admin'} onClick={onNavigate} className={menuClass}>
                {menu.label}
                {(badges[menu.to] ?? 0) > 0 && (
                  <span className="rounded-md bg-red-100 px-1.5 text-xs tabular-nums text-red-700">
                    {badges[menu.to]}
                    <span className="sr-only">건 확인 필요</span>
                  </span>
                )}
              </NavLink>
            ))}
          </div>
        ))}
      </nav>
      <div className="flex flex-col gap-2 pt-4">
        <div role="group" aria-label="화면 모드" className="flex gap-1 rounded-xl bg-gray-100 p-1">
          {THEMES.map(({ value, label }) => (
            <button
              key={value}
              type="button"
              aria-pressed={theme === value}
              onClick={() => theme !== value && toggleTheme()}
              className={`flex-1 rounded-lg py-1.5 text-xs font-semibold transition ${
                theme === value ? 'bg-white text-gray-900' : 'text-gray-500 hover:text-gray-900'
              }`}
            >
              {label}
            </button>
          ))}
        </div>
        <Link to="/" className="rounded-lg px-3 py-2 text-sm font-semibold text-gray-600 hover:bg-gray-50">
          서비스로 돌아가기
        </Link>
      </div>
    </>
  )
}
