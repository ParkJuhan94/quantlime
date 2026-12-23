import type { TelegramFeedDigest } from '../types/telegramFeed'

export interface StockContentItem {
  key: number
  date: string
  channelName: string
  text: string
  stance: string | null
}

/** 종목이 언급된 텔레그램 요약을 날짜 최신순으로 앞의 limit개만 준다. */
export function stockContentItems(stockCode: string, digests: TelegramFeedDigest[], limit: number): StockContentItem[] {
  return digests
    .map((digest) => ({
      key: digest.telegramDigestId,
      date: digest.digestDate,
      channelName: digest.channelName,
      text: digest.summary,
      stance: digest.tickers.find((ticker) => ticker.tickerCode === stockCode)?.stance ?? null,
    }))
    .sort((a, b) => b.date.localeCompare(a.date))
    .slice(0, limit)
}
