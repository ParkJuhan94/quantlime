import type { CSSProperties } from 'react'
import type { ScoreMapQuadrant } from '../../types/score'
import { formatCountChange } from '../../utils/signalMap'
import { QuadrantGlyph } from '../score/QuadrantGlyph'

/** 신호 지도의 한 구역. 이름과 종목 수를 적은 바탕이면서 구역 전체가 옆 목록의 필터 버튼이다. */
export function QuadrantPanel({
  name,
  item,
  atBottom,
  selected,
  onSelect,
  className,
  style,
}: {
  name: string
  item: ScoreMapQuadrant | undefined
  atBottom: boolean
  selected: boolean
  onSelect: (quadrant: string) => void
  className: string
  style: CSSProperties
}) {
  const change = formatCountChange(item?.change ?? null)
  return (
    <button
      type="button"
      disabled={!item}
      onClick={() => onSelect(name)}
      aria-pressed={selected}
      style={style}
      className={`flex flex-col bg-white px-3 py-2.5 text-left filter-none! @min-[460px]:px-4 ${atBottom ? 'justify-end' : ''} ${
        selected ? 'z-1 shadow-[inset_0_0_0_2px_var(--color-gray-900)]' : 'shadow-[0_0_0_1px_var(--color-gray-300)]'
      } ${className}`}
    >
      <span className="flex items-center gap-2 whitespace-nowrap text-[13px] font-semibold text-gray-900 @min-[460px]:text-sm">
        <QuadrantGlyph quadrant={name} />
        {name}
      </span>
      <span className="flex items-baseline gap-x-2 whitespace-nowrap">
        <span className="text-[20px] font-bold leading-tight tracking-tight tabular-nums text-gray-900 @min-[460px]:text-[24px]">
          {item ? item.count.toLocaleString('ko-KR') : '-'}
          {item && <span className="ml-px text-sm font-semibold tracking-normal @min-[460px]:text-base">종목</span>}
        </span>
        {change && (
          <span className="text-xs tabular-nums text-gray-500 @min-[460px]:text-[13px]">
            <span className="sr-only">전 거래일보다 </span>
            {change}
          </span>
        )}
      </span>
    </button>
  )
}
