import { describe, expect, it } from 'vitest'
import type { TelegramFeedDigest } from '../types/telegramFeed'
import { stockContentItems } from './stockContent'

const channel = { channelName: '채널', channelProfileImageUrl: null, channelUrl: '' }

function digest(id: number, digestDate: string): TelegramFeedDigest {
  const tickers = [
    { tickerCode: 'NVDA', tickerName: null, stance: 'BULLISH', confidence: 0.9 },
    { tickerCode: '005930', tickerName: '삼성전자', stance: 'BEARISH', confidence: 0.8 },
  ]
  return {
    ...channel,
    telegramDigestId: id,
    digestDate,
    updatedAt: '',
    sourcePostCount: 1,
    summary: `요약${id}`,
    tickers,
  }
}

describe('stockContentItems', () => {
  it('날짜 최신순으로 정렬하고 개수를 자른다', () => {
    const digests = [digest(2, '2026-12-08'), digest(1, '2026-12-21'), digest(3, '2026-12-14')]
    expect(stockContentItems('005930', digests, 2).map((item) => [item.key, item.date, item.text])).toEqual([
      [1, '2026-12-21', '요약1'],
      [3, '2026-12-14', '요약3'],
    ])
  })

  it('여러 종목이 태깅돼 있어도 이 종목의 의견을 고른다', () => {
    expect(stockContentItems('005930', [digest(1, '2026-12-21')], 3)[0].stance).toBe('BEARISH')
    expect(stockContentItems('035720', [digest(1, '2026-12-21')], 3)[0].stance).toBeNull()
  })
})
