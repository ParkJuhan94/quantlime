import { describe, expect, it } from 'vitest'
import type { TelegramFeedDigest } from '../types/telegramFeed'
import type { VideoFeedItem } from '../types/videoFeed'
import { mergeStockContent } from './stockContent'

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

function video(id: number, publishedAt: string): VideoFeedItem {
  return {
    ...channel,
    videoId: id,
    title: `영상${id}`,
    videoUrl: null,
    publishedAt,
    durationSec: null,
    summary: '',
    tickers: [],
  }
}

describe('mergeStockContent', () => {
  it('두 출처를 날짜 최신순으로 합치고 개수를 자른다', () => {
    const items = mergeStockContent(
      '005930',
      [digest(1, '2026-12-21'), digest(2, '2026-12-08')],
      [video(7, '2026-12-14T23:10:00')],
      2,
    )
    expect(items.map((item) => [item.key, item.date, item.text])).toEqual([
      ['telegram-1', '2026-12-21', '요약1'],
      ['video-7', '2026-12-14', '영상7'],
    ])
  })

  it('여러 종목이 태깅돼 있어도 이 종목의 의견을 고른다', () => {
    expect(mergeStockContent('005930', [digest(1, '2026-12-21')], [], 3)[0].stance).toBe('BEARISH')
    expect(mergeStockContent('005930', [], [video(7, '2026-12-14T23:10:00')], 3)[0].stance).toBeNull()
  })
})
