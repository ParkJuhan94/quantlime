import { describe, expect, it } from 'vitest'
import { parseBackfillDays } from './adminInvestorTrading'

describe('parseBackfillDays', () => {
  it('비우면 서버 기본값을 쓰도록 undefined다', () => {
    expect(parseBackfillDays('')).toBeUndefined()
    expect(parseBackfillDays('   ')).toBeUndefined()
  })

  it('1~1000 정수만 받는다', () => {
    expect(parseBackfillDays('1')).toBe(1)
    expect(parseBackfillDays('400')).toBe(400)
    expect(parseBackfillDays(' 1000 ')).toBe(1000)
  })

  it('범위를 벗어나거나 정수가 아니면 null이다', () => {
    for (const raw of ['0', '-5', '1001', '1.5', 'abc']) expect(parseBackfillDays(raw)).toBeNull()
  })
})
