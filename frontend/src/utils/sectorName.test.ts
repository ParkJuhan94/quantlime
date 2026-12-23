import { describe, expect, it } from 'vitest'
import { formatSectorName } from './sectorName'

describe('formatSectorName', () => {
  it('해외 업종 코드를 이름으로 바꾼다', () => {
    expect(formatSectorName('710')).toBe('반도체 및 반도체장비')
    expect(formatSectorName('010')).toBe('에너지 및 관련 서비스')
  })

  it('국내 업종 이름은 그대로 둔다', () => {
    expect(formatSectorName('통신 및 방송 장비 제조업')).toBe('통신 및 방송 장비 제조업')
  })

  it('미분류(000)와 모르는 코드, 빈 값은 숨긴다', () => {
    for (const value of ['000', '999', '', '  ', null, undefined]) {
      expect(formatSectorName(value)).toBeNull()
    }
  })
})
