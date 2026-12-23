import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { Link, Outlet, useLocation, useNavigationType } from 'react-router-dom'
import { AdminSideNav } from '../../components/admin/AdminSideNav'
import { ErrorBoundary } from '../../components/common/ErrorBoundary'
import { NotificationBell } from '../../components/layout/NotificationBell'
import { useMediaQuery } from '../../hooks/useMediaQuery'
import { useFcmRegistration } from '../../notification/useFcmRegistration'

// 서비스로 돌아가는 길은 이 로고 하나다(따로 버튼을 두지 않는다)
function AdminLogo() {
  return (
    <Link to="/" title="서비스로 돌아가기" aria-label="퀀트라임 서비스로 돌아가기" className="flex items-center gap-2">
      <img src="/favicon.svg" alt="" className="h-6 w-6" />
      <span className="flex items-baseline gap-1.5 whitespace-nowrap">
        <span className="font-logo text-base font-bold tracking-tight text-gray-900">퀀트라임</span>
        <span className="text-xs font-semibold text-gray-500">관리자</span>
      </span>
    </Link>
  )
}

// 관리자 전용 틀 - 서비스 헤더 없이 왼쪽 메뉴와 본문만 둔다. 좁은 화면에서는 위쪽 버튼으로 메뉴를 연다.
export function AdminLayout() {
  const { pathname } = useLocation()
  const navigationType = useNavigationType()
  const isDesktop = useMediaQuery('(min-width: 1024px)')
  const [menuOpen, setMenuOpen] = useState(false)
  const menuButtonRef = useRef<HTMLButtonElement>(null)

  // 서비스에서는 AppHeader가 하는 푸시 등록 - 관리자 화면에는 그 헤더가 없어 여기서 한다.
  useFcmRegistration()

  // 메뉴로 화면을 옮기면 맨 위에서 시작한다. 뒤로 가기는 브라우저가 되돌린 위치를 그대로 둔다
  useLayoutEffect(() => {
    if (navigationType !== 'POP') window.scrollTo(0, 0)
  }, [pathname, navigationType])

  function closeMenu() {
    setMenuOpen(false)
    menuButtonRef.current?.focus()
  }

  useEffect(() => {
    if (!menuOpen) return
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') closeMenu()
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [menuOpen])

  return (
    <div className="min-h-dvh lg:flex">
      {isDesktop ? (
        <aside className="sticky top-0 z-20 flex h-dvh w-56 shrink-0 flex-col border-r border-gray-200 bg-admin-nav px-3 py-4">
          <div className="mb-4 flex items-center justify-between pl-3">
            <AdminLogo />
            <NotificationBell align="left" />
          </div>
          <AdminSideNav />
        </aside>
      ) : (
        <header className="sticky top-0 z-20 flex items-center gap-2 border-b border-gray-200 bg-admin-nav px-4 py-2">
          <button
            ref={menuButtonRef}
            type="button"
            onClick={() => setMenuOpen(true)}
            aria-label="관리자 메뉴 열기"
            aria-expanded={menuOpen}
            className="flex h-9 w-9 items-center justify-center rounded-lg text-gray-600 hover:bg-gray-100"
          >
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
              <path d="M3 6h18M3 12h18M3 18h18" strokeLinecap="round" />
            </svg>
          </button>
          <AdminLogo />
          <div className="ml-auto">
            <NotificationBell />
          </div>
        </header>
      )}

      {!isDesktop && menuOpen && (
        <div className="fixed inset-0 z-40 bg-black/35" onClick={closeMenu}>
          <div
            role="dialog"
            aria-modal="true"
            aria-label="관리자 메뉴"
            onClick={(event) => event.stopPropagation()}
            className="flex h-full w-64 flex-col bg-admin-nav px-3 py-4 shadow-2xl"
          >
            <div className="mb-4 flex items-center justify-between pl-3">
              <AdminLogo />
              <button
                type="button"
                autoFocus
                onClick={closeMenu}
                aria-label="관리자 메뉴 닫기"
                className="flex h-9 w-9 items-center justify-center rounded-lg text-gray-500 hover:bg-gray-100"
              >
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                  <path d="M6 6l12 12M18 6 6 18" strokeLinecap="round" />
                </svg>
              </button>
            </div>
            <AdminSideNav onNavigate={() => setMenuOpen(false)} />
          </div>
        </div>
      )}

      <main className="min-w-0 flex-1 px-4 py-6 lg:px-8">
        <div className="max-w-[90rem]">
          {/* 한 화면이 깨져도 메뉴로 다른 화면에 갈 수 있게 본문만 감싼다(App.tsx와 같은 방식) */}
          <ErrorBoundary key={pathname}>
            <Outlet />
          </ErrorBoundary>
        </div>
      </main>
    </div>
  )
}
