import type { StockFundamentalsResponse } from '../../types/stock'

function formatMarketCap(value: number | null): string | null {
  if (value == null) return null
  return `${(value / 1_000_000_000_000).toLocaleString('ko-KR', { maximumFractionDigits: 1 })}조`
}

function formatRatio(value: number | null, suffix = ''): string | null {
  if (value == null) return null
  return `${value.toLocaleString('ko-KR', { maximumFractionDigits: 2 })}${suffix}`
}

// 값 없는 항목(네이버 비공식 API 파싱 실패 가능)은 조용히 숨긴다.
export function FundamentalsRow({ fundamentals }: { fundamentals: StockFundamentalsResponse | undefined }) {
  if (!fundamentals) return null

  const items: { label: string; value: string | null }[] = [
    { label: '시가총액', value: formatMarketCap(fundamentals.marketCap) },
    { label: 'PER', value: formatRatio(fundamentals.per) },
    { label: 'Fwd PER', value: formatRatio(fundamentals.forwardPer) },
    { label: 'PBR', value: formatRatio(fundamentals.pbr) },
    { label: 'PSR', value: formatRatio(fundamentals.psr) },
    { label: '부채비율', value: formatRatio(fundamentals.debtRatio, '%') },
  ].filter((item) => item.value != null)

  if (items.length === 0) return null

  return (
    <dl className="grid grid-cols-3 gap-x-3 gap-y-3.5">
      {items.map((item) => (
        <div key={item.label}>
          <dt className="text-[13px] text-gray-600">{item.label}</dt>
          <dd className="text-[15px] font-semibold tabular-nums text-gray-900">{item.value}</dd>
        </div>
      ))}
    </dl>
  )
}
