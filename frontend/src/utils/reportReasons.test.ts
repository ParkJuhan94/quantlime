import { describe, expect, it } from 'vitest'
import { formatReportReasons } from './reportReasons'

describe('formatReportReasons', () => {
  it('사유가 없으면 null이라 줄을 그리지 않는다', () => {
    expect(formatReportReasons([])).toBeNull()
  })

  it('서버 순서 그대로 "라벨 건수"를 가운뎃점으로 잇는다', () => {
    expect(
      formatReportReasons([
        { reason: 'SPAM', label: '도배/스팸', count: 2 },
        { reason: 'ABUSE', label: '욕설/비방', count: 1 },
      ]),
    ).toBe('도배/스팸 2 · 욕설/비방 1')
  })
})
