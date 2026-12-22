import type { TelegramFeedDigest } from '../types/telegramFeed'
import type { VideoFeedItem } from '../types/videoFeed'

export interface StockContentItem {
  key: string
  kind: 'telegram' | 'video'
  date: string
  channelName: string
  text: string
  stance: string | null
}

interface TaggedTicker {
  tickerCode: string
  stance: string
}

function stanceOf(tickers: TaggedTicker[], stockCode: string): string | null {
  return tickers.find((ticker) => ticker.tickerCode === stockCode)?.stance ?? null
}

/** 종목이 언급된 텔레그램 요약과 영상 요약을 날짜 최신순으로 합쳐 앞의 limit개만 준다. */
export function mergeStockContent(
  stockCode: string,
  digests: TelegramFeedDigest[],
  videos: VideoFeedItem[],
  limit: number,
): StockContentItem[] {
  const items: StockContentItem[] = [
    ...digests.map((digest) => ({
      key: `telegram-${digest.telegramDigestId}`,
      kind: 'telegram' as const,
      date: digest.digestDate,
      channelName: digest.channelName,
      text: digest.summary,
      stance: stanceOf(digest.tickers, stockCode),
    })),
    ...videos.map((video) => ({
      key: `video-${video.videoId}`,
      kind: 'video' as const,
      date: video.publishedAt.slice(0, 10),
      channelName: video.channelName,
      text: video.title,
      stance: stanceOf(video.tickers, stockCode),
    })),
  ]
  return items.sort((a, b) => b.date.localeCompare(a.date)).slice(0, limit)
}
