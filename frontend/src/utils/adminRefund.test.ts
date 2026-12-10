import { describe, expect, it } from 'vitest'
import { describeRefundError, parseRefundAmount, refundEndsSubscription, validateRefundForm } from './adminRefund'

describe('adminRefund', () => {
  it('환불액이 일할액 이상이면 구독이 끝나고, 미만이면 유지된다', () => {
    expect(refundEndsSubscription(7636, 7636)).toBe(true)
    expect(refundEndsSubscription(23700, 7636)).toBe(true)
    expect(refundEndsSubscription(1000, 7636)).toBe(false)
  })

  it('금액 입력의 쉼표·공백·"원"을 허용하고 숫자가 아니면 null이다', () => {
    expect(parseRefundAmount('17,000원')).toBe(17000)
    expect(parseRefundAmount(' 500 ')).toBe(500)
    expect(parseRefundAmount('1.5')).toBeNull()
    expect(parseRefundAmount('')).toBeNull()
  })

  it('금액은 1원 이상 결제액 이하, 사유는 필수 200자 이하다', () => {
    expect(validateRefundForm('0', '사유', 23700)).toContain('1원 이상')
    expect(validateRefundForm('23701', '사유', 23700)).toContain('23,700원')
    expect(validateRefundForm('1000', '  ', 23700)).toContain('사유')
    expect(validateRefundForm('1000', 'a'.repeat(201), 23700)).toContain('200자')
    expect(validateRefundForm('23700', '중복 결제', 23700)).toBeNull()
  })

  it('PAY_ 오류는 503이어도 서버 문구를 그대로 보여준다', () => {
    const error = { response: { status: 503, data: { code: 'PAY_011', message: '같은 요청으로 다시 시도' } } }
    expect(describeRefundError(error)).toBe('같은 요청으로 다시 시도')
  })

  it('그 밖의 오류는 관리자 공통 문구로 바꾼다', () => {
    expect(describeRefundError({ response: { status: 403 } })).toBe('관리자 권한이 필요해요.')
  })
})
