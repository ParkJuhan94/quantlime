import { Navigate, Route, Routes } from 'react-router-dom'
import { AdminRoute } from '../../auth/AdminRoute'
import { AdminBatchPage } from './AdminBatchPage'
import { AdminJobsPage } from './AdminJobsPage'
import { AdminLayout } from './AdminLayout'
import { AdminModerationPage } from './AdminModerationPage'
import { AdminNoticePage } from './AdminNoticePage'
import { AdminNotificationPage } from './AdminNotificationPage'
import { AdminPaymentPage } from './AdminPaymentPage'
import { AdminTelegramFeedPage } from './AdminTelegramFeedPage'
import { AdminVideoFeedPage } from './AdminVideoFeedPage'

export function AdminRoutes() {
  return (
    <Routes>
      <Route element={<AdminRoute />}>
        <Route path="/admin" element={<AdminLayout />}>
          {/* 전체 알림 발송처럼 되돌릴 수 없는 화면을 첫 화면으로 두지 않는다 */}
          <Route index element={<Navigate to="batch" replace />} />
          <Route path="notices" element={<AdminNoticePage />} />
          <Route path="notifications" element={<AdminNotificationPage />} />
          <Route path="moderation" element={<AdminModerationPage />} />
          <Route path="payments" element={<AdminPaymentPage />} />
          <Route path="video-feed" element={<AdminVideoFeedPage />} />
          <Route path="telegram-feed" element={<AdminTelegramFeedPage />} />
          <Route path="jobs" element={<AdminJobsPage />} />
          <Route path="batch" element={<AdminBatchPage />} />
          {/* 작업 실행 화면으로 합치기 전 주소. 문서와 북마크에 남아 있을 수 있다 */}
          <Route path="data-ops" element={<Navigate to="/admin/jobs" replace />} />
          <Route path="backtest" element={<Navigate to="/admin/jobs?tab=backtest" replace />} />
          <Route path="*" element={<Navigate to="/admin" replace />} />
        </Route>
      </Route>
    </Routes>
  )
}
