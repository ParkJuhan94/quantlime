// 종목별 투자자 매매동향 백필 입력. 서버 기준은 days 1~1000, 비우면 기본 400이다(DataOpsAdminController).
export const INVESTOR_TRADING_BACKFILL = { min: 1, max: 1000, default: 400 } as const

// 입력 문자열을 days 파라미터로. 비었으면 undefined(서버 기본값), 범위를 벗어나거나 정수가 아니면 null(실행 불가)
export function parseBackfillDays(raw: string): number | undefined | null {
  const text = raw.trim()
  if (text === '') return undefined
  const days = Number(text)
  if (!Number.isInteger(days) || days < INVESTOR_TRADING_BACKFILL.min || days > INVESTOR_TRADING_BACKFILL.max) {
    return null
  }
  return days
}
