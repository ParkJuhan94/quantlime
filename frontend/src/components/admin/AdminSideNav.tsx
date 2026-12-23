import { Link, NavLink } from 'react-router-dom'
import { useTheme } from '../../hooks/useTheme'

// 관리 기능이 늘어나면 그룹과 항목만 추가한다.
const ADMIN_MENU_GROUPS = [
  {
    title: '운영',
    menus: [
      { to: '/admin/batch', label: '배치 실행' },
      { to: '/admin/data-ops', label: '데이터 복구' },
      { to: '/admin/backtest', label: '백테스트' },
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
  return `rounded-lg px-3 py-2 text-sm font-semibold transition ${
    isActive ? 'bg-gray-100 text-gray-900' : 'text-gray-600 hover:bg-gray-50 hover:text-gray-900'
  }`
}

// 메뉴 목록과 그 아래 화면 모드·돌아가기. 넓은 화면의 고정 메뉴와 좁은 화면의 서랍이 함께 쓴다.
export function AdminSideNav({ onNavigate }: { onNavigate?: () => void }) {
  const { theme, toggleTheme } = useTheme()

  return (
    <>
      <nav aria-label="관리자 메뉴" className="flex min-h-0 flex-1 flex-col gap-4 overflow-y-auto">
        {ADMIN_MENU_GROUPS.map((group) => (
          <div key={group.title} className="flex flex-col gap-0.5">
            <span className="px-3 pb-1 text-xs font-semibold text-gray-500">{group.title}</span>
            {group.menus.map((menu) => (
              <NavLink key={menu.to} to={menu.to} onClick={onNavigate} className={menuClass}>
                {menu.label}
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
