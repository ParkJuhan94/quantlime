import { NavLink } from 'react-router-dom'
import { useAdminCommunityStatus, useAdminContentStatus } from '../../hooks/queries/useAdminStatus'
import { useBatchExecutions } from '../../hooks/queries/useBatchExecutions'
import { useTheme } from '../../hooks/useTheme'
import { menuBadges, STATUS_EXECUTION_LIMIT } from '../../utils/adminOverview'

// 관리 기능이 늘어나면 그룹과 항목만 추가한다. icon은 24x24 선 아이콘의 path다.
const ADMIN_MENU_GROUPS = [
  {
    title: '운영',
    menus: [
      { to: '/admin', icon: 'M3 12h4l3 8 4-16 3 8h4', label: '운영 상태' },
      { to: '/admin/jobs', icon: 'M7 4.5v15l12-7.5z', label: '작업 실행' },
      { to: '/admin/batch', icon: 'M12 7v5l3 2M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0z', label: '실행 이력' },
    ],
  },
  {
    title: '콘텐츠',
    menus: [
      { to: '/admin/video-feed', icon: 'M3 6h18v12H3zM10 9.5v5l4.5-2.5z', label: '영상 수집' },
      {
        to: '/admin/telegram-feed',
        icon: 'M21 4 3 11l6 2.5M21 4l-4 16-8-6.5M21 4 9 13.5V19l3-3',
        label: '텔레그램 수집',
      },
    ],
  },
  {
    title: '커뮤니티',
    menus: [
      { to: '/admin/notices', icon: 'M4 10v4h4l8 4V6l-8 4zM19 9.5a4 4 0 0 1 0 5', label: '공지 관리' },
      { to: '/admin/notifications', icon: 'M6 16V10a6 6 0 1 1 12 0v6l1.5 2h-15zM10 21h4', label: '알림 발송' },
      { to: '/admin/moderation', icon: 'M5 21V4h13l-3 4.5 3 4.5H5', label: '신고 관리' },
    ],
  },
  {
    title: '결제',
    menus: [{ to: '/admin/payments', icon: 'M3 6h18v12H3zM3 10.5h18M7 15h3', label: '결제·환불' }],
  },
]

const THEMES = [
  { value: 'light', label: '라이트' },
  { value: 'dark', label: '다크' },
] as const

// 선택된 메뉴는 글자색이 아니라 배경색으로 표시한다(frontend/CLAUDE.md 디자인 규칙).
function menuClass({ isActive }: { isActive: boolean }) {
  return `flex items-center gap-2.5 rounded-lg px-3 py-3 text-sm font-semibold transition lg:py-2 ${
    isActive ? 'bg-gray-100 text-gray-900' : 'text-gray-800 hover:bg-gray-50'
  }`
}

// 메뉴 목록과 그 아래 화면 모드. 넓은 화면의 고정 메뉴와 좁은 화면의 서랍이 함께 쓴다.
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
      <nav aria-label="관리자 메뉴" className="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto">
        {ADMIN_MENU_GROUPS.map((group) => (
          <div
            key={group.title}
            role="group"
            aria-label={group.title}
            className="flex flex-col gap-0.5 border-t border-gray-200 pt-3 first:border-t-0 first:pt-0"
          >
            <span className="px-3 pb-1 text-xs text-gray-500">{group.title}</span>
            {group.menus.map((menu) => (
              <NavLink key={menu.to} to={menu.to} end={menu.to === '/admin'} onClick={onNavigate} className={menuClass}>
                <svg
                  aria-hidden="true"
                  className="h-[18px] w-[18px] shrink-0 text-gray-500"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="1.8"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                >
                  <path d={menu.icon} />
                </svg>
                {menu.label}
                {/* text-white는 다크에서 어두운 값으로 뒤집혀 밝은 빨강 위에서도 잘 읽힌다 */}
                {(badges[menu.to] ?? 0) > 0 && (
                  <span className="ml-auto rounded-md bg-red-600 px-1.5 text-xs tabular-nums text-white">
                    {badges[menu.to]}
                    <span className="sr-only">건 확인 필요</span>
                  </span>
                )}
              </NavLink>
            ))}
          </div>
        ))}
      </nav>
      <div className="pt-4">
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
      </div>
    </>
  )
}
