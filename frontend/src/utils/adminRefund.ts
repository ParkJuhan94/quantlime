import { describeAdminError } from './adminError'

// 관리자 환불 화면의 순수 로직. 정책의 원본은 백엔드 RefundPolicy다 - 여기서는 입력 검증과 미리보기만 한다.

export const REFUND_REASON_MAX_LENGTH = 200

// 백엔드와 같은 규칙: 환불액이 일할액 이상이면 남은 기간을 전부 돌려준 것이라 구독이 바로 끝난다
export function refundEndsSubscription(amount: number, proratedAmount: number): boolean {
  return amount >= proratedAmount
}

export function parseRefundAmount(raw: string): number | null {
  const normalized = raw.replace(/[,\s원]/g, '')
  if (!/^\d+$/.test(normalized)) return null
  return Number(normalized)
}

export function validateRefundForm(rawAmount: string, reason: string, paidAmount: number): string | null {
  const amount = parseRefundAmount(rawAmount)
  if (amount === null || amount < 1) return '환불 금액을 1원 이상 숫자로 입력해 주세요.'
  if (amount > paidAmount) return `환불 금액은 결제 금액(${paidAmount.toLocaleString()}원) 이하여야 해요.`
  const trimmed = reason.trim()
  if (!trimmed) return '환불 사유를 입력해 주세요.'
  if (trimmed.length > REFUND_REASON_MAX_LENGTH) return `환불 사유는 ${REFUND_REASON_MAX_LENGTH}자 이하여야 해요.`
  return null
}

interface MaybeRefundError {
  response?: { data?: { code?: string; message?: string } | string }
}

// 환불 오류(PAY_xxx)는 서버 문구가 다음 행동을 안내한다 - 특히 503 PAY_011("같은 요청으로 다시 시도")은
// describeAdminError의 일반 503 문구("잠시 뒤 결과를 확인")로 덮이면 안 된다.
export function describeRefundError(error: unknown): string {
  const data = (error as MaybeRefundError | null)?.response?.data
  if (data && typeof data === 'object' && data.code?.startsWith('PAY_') && data.message) {
    return data.message
  }
  return describeAdminError(error)
}
