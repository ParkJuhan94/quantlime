import { useEffect, useState } from 'react'
import { Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { AppHeader } from './components/layout/AppHeader'
import { AppSidePanel } from './components/layout/AppSidePanel'
import { useMediaQuery } from './hooks/useMediaQuery'
import { Toast } from './components/common/Toast'
import { ErrorBoundary } from './components/common/ErrorBoundary'
import { OAuthCallbackPage } from './pages/OAuthCallbackPage'
import { HomePage } from './pages/HomePage'
import { FeedPage } from './pages/FeedPage'
import { VideoFeedPage } from './pages/VideoFeedPage'
import { TelegramFeedPage } from './pages/TelegramFeedPage'
import { NoticeDetailPage } from './pages/NoticeDetailPage'
import { NoticeListPage } from './pages/NoticeListPage'
import { StockDetailPage } from './pages/StockDetailPage'
import { BacktestPage } from './pages/BacktestPage'
import { IndexDetailPage } from './pages/IndexDetailPage'
import { MyInfoPage } from './pages/MyInfoPage'
import { SubscribePage } from './pages/SubscribePage'
import { PaymentResultPage } from './pages/PaymentResultPage'
import { ProtectedRoute } from './auth/ProtectedRoute'
import { AdminRoute } from './auth/AdminRoute'
import { AdminLayout } from './pages/admin/AdminLayout'
import { AdminBacktestPage } from './pages/admin/AdminBacktestPage'
import { AdminBatchPage } from './pages/admin/AdminBatchPage'
import { AdminDataOpsPage } from './pages/admin/AdminDataOpsPage'
import { AdminModerationPage } from './pages/admin/AdminModerationPage'
import { AdminNoticePage } from './pages/admin/AdminNoticePage'
import { AdminNotificationPage } from './pages/admin/AdminNotificationPage'
import { AdminPaymentPage } from './pages/admin/AdminPaymentPage'
import { AdminTelegramFeedPage } from './pages/admin/AdminTelegramFeedPage'
import { AdminVideoFeedPage } from './pages/admin/AdminVideoFeedPage'
import { logoutToast } from './auth/logoutToast'

// OAuth 콜백/결제 체크아웃 화면에는 관심종목 패널을 띄우지 않는다.
const ROUTE_PREFIXES_WITHOUT_SIDE_PANEL = ['/oauth/callback', '/subscribe', '/admin']

function App() {
  const [panelWidth, setPanelWidth] = useState(0)
  const [showLogoutToast, setShowLogoutToast] = useState(false)
  const location = useLocation()
  // lg(1024px) 미만에서는 관심종목 사이드바를 아예 마운트하지 않는다 - 모바일
  // 화면 폭이 좁아 상시 노출할 공간이 없다(2026-09 모바일 반응형 대응).
  const isDesktop = useMediaQuery('(min-width: 1024px)')
  const showSidePanel =
    isDesktop && !ROUTE_PREFIXES_WITHOUT_SIDE_PANEL.some((prefix) => location.pathname.startsWith(prefix))

  // 세션 만료로 인한 강제 로그아웃(api/client.ts)은 React 상태 밖에서
  // window.location.assign으로 풀 페이지 이동을 하므로 sessionStorage
  // 플래그를 이 마운트 시점에 소비해 토스트를 띄운다. 명시적 로그아웃
  // (AppHeader)은 SPA 내 navigate()라 App이 리마운트되지 않으므로
  // onLoggedOut 콜백으로 직접 처리한다(아래 AppHeader).
  useEffect(() => {
    if (logoutToast.consumeLogoutToast()) {
      setShowLogoutToast(true)
    }
  }, [])

  return (
    <div className="min-h-screen bg-page">
      <div
        className="transition-[margin-right] duration-200 ease-in-out"
        style={{ marginRight: showSidePanel ? panelWidth : 0 }}
      >
        <AppHeader onLoggedOut={() => setShowLogoutToast(true)} showThemeToggle={!showSidePanel} />
        <main className="mx-auto max-w-7xl px-4 py-6">
          {/* key=pathname으로 라우트가 바뀔 때마다 경계 상태를 리셋한다 -
              한 페이지에서 렌더 에러가 나도 다른 페이지로 이동하면 다시
              정상 렌더를 시도할 수 있게(전체 새로고침 없이). */}
          <ErrorBoundary key={location.pathname}>
            <Routes>
              <Route path="/oauth/callback/:provider" element={<OAuthCallbackPage />} />
              <Route path="/stocks/:stockCode" element={<StockDetailPage />} />
              <Route path="/stocks/:stockCode/backtest" element={<BacktestPage />} />
              <Route path="/" element={<HomePage />} />
              <Route path="/feed" element={<FeedPage />} />
              <Route path="/videos" element={<VideoFeedPage />} />
              <Route path="/telegram" element={<TelegramFeedPage />} />
              <Route path="/notices" element={<NoticeListPage />} />
              <Route path="/notices/:noticeId" element={<NoticeDetailPage />} />
              <Route element={<ProtectedRoute />}>
                <Route path="/me" element={<MyInfoPage />} />
                <Route path="/subscribe" element={<SubscribePage />} />
                <Route path="/subscribe/result" element={<PaymentResultPage />} />
              </Route>
              <Route element={<AdminRoute />}>
                {/* 화면 전체가 시세라 관리자만 연다(주소로 직접 들어오면 홈으로) */}
                <Route path="/indices/:code" element={<IndexDetailPage />} />
                <Route path="/admin" element={<AdminLayout />}>
                  <Route index element={<Navigate to="notifications" replace />} />
                  <Route path="notices" element={<AdminNoticePage />} />
                  <Route path="notifications" element={<AdminNotificationPage />} />
                  <Route path="moderation" element={<AdminModerationPage />} />
                  <Route path="payments" element={<AdminPaymentPage />} />
                  <Route path="video-feed" element={<AdminVideoFeedPage />} />
                  <Route path="telegram-feed" element={<AdminTelegramFeedPage />} />
                  <Route path="backtest" element={<AdminBacktestPage />} />
                  <Route path="batch" element={<AdminBatchPage />} />
                  <Route path="data-ops" element={<AdminDataOpsPage />} />
                </Route>
              </Route>
              <Route path="*" element={<Navigate to="/" replace />} />
            </Routes>
          </ErrorBoundary>
        </main>
      </div>

      {showSidePanel && <AppSidePanel onWidthChange={setPanelWidth} />}
      {showLogoutToast && <Toast message="퀀트라임에서 로그아웃 됐어요" onDismiss={() => setShowLogoutToast(false)} />}
    </div>
  )
}

export default App
