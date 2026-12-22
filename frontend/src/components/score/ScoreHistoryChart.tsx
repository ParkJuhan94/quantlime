import { useState, type PointerEvent } from 'react'
import type { ScorePointResponse } from '../../types/score'
import { QUADRANT_LINE_COLORS, QUADRANT_ORDER } from '../../utils/quadrantStyle'
import { formatScore, formatScoreDate } from '../../utils/scoreFormat'
import { scoreLinePath } from '../../utils/scoreHistory'

// 두 점수의 흐름과 날마다의 상태(아래 리본). x축은 날짜 간격이 아니라 거래일 순서다. 글자는 늘어나는 SVG 밖에 둔다 -
// viewBox를 가로로 늘리면 안에 있는 글자가 찌그러진다.
export function ScoreHistoryChart({ points }: { points: ScorePointResponse[] }) {
  const [hoverIndex, setHoverIndex] = useState<number | null>(null)
  const lastIndex = points.length - 1
  const activeIndex = Math.min(hoverIndex ?? lastIndex, lastIndex)
  const active = points[activeIndex]

  function handlePointer(event: PointerEvent<HTMLDivElement>) {
    const rect = event.currentTarget.getBoundingClientRect()
    const ratio = (event.clientX - rect.left) / rect.width
    setHoverIndex(Math.min(lastIndex, Math.max(0, Math.round(ratio * lastIndex))))
  }

  return (
    <section className="rounded-xl border border-gray-200 bg-white p-4">
      <h2 className="text-sm font-semibold text-gray-900">최근 {points.length}거래일 점수 흐름</h2>
      <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs tabular-nums text-gray-500">
        <span>{formatScoreDate(active.scoreDate)}</span>
        <LegendLine className="bg-gray-900" label="추세추종" value={active.trendScore} />
        <LegendLine className="bg-gray-400" label="평균회귀" value={active.meanReversionScore} />
        <span className="font-medium text-gray-700">{active.quadrant ?? '-'}</span>
      </div>

      <div className="mt-3 flex gap-2">
        <div
          className="relative min-w-0 flex-1 touch-pan-y"
          onPointerMove={handlePointer}
          onPointerDown={handlePointer}
          onPointerLeave={() => setHoverIndex(null)}
        >
          <svg
            role="img"
            aria-label={`최근 ${points.length}거래일의 추세추종과 평균회귀 점수`}
            viewBox="0 0 100 100"
            preserveAspectRatio="none"
            className="block h-52 w-full overflow-visible"
          >
            <path d="M0 0H100M0 100H100" className="stroke-gray-200" vectorEffect="non-scaling-stroke" />
            <path d="M0 50H100" className="stroke-gray-300" strokeDasharray="4 4" vectorEffect="non-scaling-stroke" />
            <path
              d={scoreLinePath(points.map((point) => point.meanReversionScore))}
              fill="none"
              className="stroke-gray-400"
              strokeWidth="2"
              strokeLinejoin="round"
              vectorEffect="non-scaling-stroke"
            />
            <path
              d={scoreLinePath(points.map((point) => point.trendScore))}
              fill="none"
              className="stroke-gray-900"
              strokeWidth="2"
              strokeLinejoin="round"
              vectorEffect="non-scaling-stroke"
            />
          </svg>
          {hoverIndex != null && (
            <span
              aria-hidden="true"
              className="pointer-events-none absolute top-0 h-52 w-px bg-gray-300"
              style={{ left: `${(activeIndex / lastIndex) * 100}%` }}
            />
          )}
          <div aria-hidden="true" className="mt-2 flex h-3 gap-px overflow-hidden rounded">
            {points.map((point) => (
              <span
                key={point.scoreDate}
                className="flex-1 bg-gray-200"
                style={point.quadrant ? { backgroundColor: QUADRANT_LINE_COLORS[point.quadrant] } : undefined}
              />
            ))}
          </div>
        </div>
        <div aria-hidden="true" className="relative h-52 w-6 text-[11px] leading-none text-gray-400">
          <span className="absolute top-0">100</span>
          <span className="absolute top-1/2 -translate-y-1/2">50</span>
          <span className="absolute bottom-0">0</span>
        </div>
      </div>
      <div className="mr-8 mt-1 flex justify-between text-[11px] text-gray-400">
        <span>{formatScoreDate(points[0].scoreDate)}</span>
        <span>{formatScoreDate(points[lastIndex].scoreDate)}</span>
      </div>
      <ul className="mt-3 flex flex-wrap gap-x-3 gap-y-1 text-[11px] text-gray-500">
        {QUADRANT_ORDER.map((quadrant) => (
          <li key={quadrant} className="flex items-center gap-1">
            <span
              aria-hidden="true"
              className="h-2 w-2 rounded-full"
              style={{ backgroundColor: QUADRANT_LINE_COLORS[quadrant] }}
            />
            {quadrant}
          </li>
        ))}
      </ul>
    </section>
  )
}

function LegendLine({ className, label, value }: { className: string; label: string; value: number | null }) {
  return (
    <span className="flex items-center gap-1.5">
      <span aria-hidden="true" className={`h-0.5 w-3 ${className}`} />
      {label} <span className="font-semibold text-gray-900">{formatScore(value)}</span>
    </span>
  )
}
