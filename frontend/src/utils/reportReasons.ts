import type { AdminReportReasonCount } from '../types/admin'

// 관리자 신고 관리 목록의 사유 한 줄 - "도배/스팸 2 · 욕설/비방 1". 순서는 서버가 정한 그대로 쓴다.
export function formatReportReasons(reasons: AdminReportReasonCount[]): string | null {
  if (reasons.length === 0) return null
  return reasons.map(({ label, count }) => `${label} ${count}`).join(' · ')
}
