import { useState, type PointerEvent } from 'react'
import type { ScorePointResponse } from '../../types/score'
import { QUADRANT_LINE_COLORS } from '../../utils/quadrantStyle'
import { formatScore, formatScoreDate } from '../../utils/scoreFormat'
import { dayCenter, scoreLinePath, stateChangeTitle, stateRuns } from '../../utils/scoreHistory'

const PLOT_HEIGHT = 'h-[190px] @min-[560px]:h-[270px]'
const TOOLTIP_WIDTH = 176
// 오른쪽 끝 이름표 두 개가 겹치지 않는 최소 간격(점수 단위).
const LABEL_GAP = 8

/**
 * 두 점수의 흐름을 그날의 상태 색 위에 겹쳐 그린다. x축은 날짜 간격이 아니라 거래일 순서다. 글자는 늘어나는 SVG 밖에 둔다 -
 * viewBox를 가로로 늘리면 안에 있는 글자가 찌그러진다.
 */
export function ScoreHistoryChart({ points }: { points: ScorePointResponse[] }) {
  const [hoverIndex, setHoverIndex] = useState<number | null>(null)
  const count = points.length
  const latest = points[count - 1]
  const hovered = hoverIndex == null ? undefined : points[hoverIndex]
  const runs = stateRuns(points)
  const title = stateChangeTitle(points)
  const [trendLabel, meanReversionLabel] = spreadLabels(latest.trendScore, latest.meanReversionScore)

  function handlePointer(event: PointerEvent<HTMLDivElement>) {
    const rect = event.currentTarget.getBoundingClientRect()
    const ratio = (event.clientX - rect.left) / rect.width
    setHoverIndex(Math.min(count - 1, Math.max(0, Math.floor(ratio * count))))
  }

  return (
    <section className="@container">
      <h2 className="break-keep text-[17px] font-bold leading-snug tracking-tight text-gray-900">{title}</h2>
      <p className="mt-1 break-keep text-[13px] text-gray-600">
        {formatScoreDate(latest.scoreDate)} 종가 기준. 배경색이 그날의 상태이고, 가운데 선이 50점입니다.
        {runs.some(({ quadrant }) => quadrant == null) && ' 배경이 빈 날은 자료가 부족해 상태를 정하지 못했습니다.'}
      </p>
      <p className="mt-4 flex gap-4 text-[13px] tabular-nums @min-[560px]:hidden">
        <span className="font-semibold text-gray-900">추세추종 {formatScore(latest.trendScore)}</span>
        <span className="text-gray-600">점선: 평균회귀 {formatScore(latest.meanReversionScore)}</span>
      </p>

      <div className="mt-2 @min-[560px]:mt-4 @min-[560px]:pr-[118px]">
        <div aria-hidden="true" className="relative h-5 text-xs leading-4 text-gray-600">
          {runs.map(({ quadrant, start, length }) => (
            // 구간이 이름보다 좁으면 이름이 둘째 줄로 밀려 가려진다.
            <span
              key={start}
              className="absolute top-0 flex h-4 flex-wrap overflow-hidden"
              style={{ left: `${(start / count) * 100}%`, width: `${(length / count) * 100}%` }}
            >
              <span className="h-4 w-px" />
              <span className="whitespace-nowrap px-1">{quadrant}</span>
            </span>
          ))}
        </div>

        <div
          className={`relative touch-pan-y ${PLOT_HEIGHT}`}
          onPointerMove={handlePointer}
          onPointerDown={handlePointer}
          onPointerLeave={() => setHoverIndex(null)}
        >
          <svg
            role="img"
            aria-label={`${title}. 최근 추세추종 ${formatScore(latest.trendScore)}, 평균회귀 ${formatScore(latest.meanReversionScore)}`}
            viewBox="0 0 100 100"
            preserveAspectRatio="none"
            className="block h-full w-full overflow-visible"
          >
            {runs.map(
              ({ quadrant, start, length }) =>
                quadrant && (
                  <rect
                    key={start}
                    x={(start / count) * 100}
                    width={(length / count) * 100}
                    height="100"
                    fill={QUADRANT_LINE_COLORS[quadrant]}
                    fillOpacity="0.16"
                  />
                ),
            )}
            <path d="M0 50H100" className="stroke-gray-400" vectorEffect="non-scaling-stroke" />
            <path
              d={scoreLinePath(points.map((point) => point.meanReversionScore))}
              fill="none"
              className="stroke-gray-600"
              strokeWidth="1.7"
              strokeDasharray="1 4"
              strokeLinecap="round"
              vectorEffect="non-scaling-stroke"
            />
            <path
              d={scoreLinePath(points.map((point) => point.trendScore))}
              fill="none"
              className="stroke-gray-900"
              strokeWidth="2.4"
              strokeLinejoin="round"
              vectorEffect="non-scaling-stroke"
            />
          </svg>

          {hoverIndex != null && (
            <span
              aria-hidden="true"
              className="pointer-events-none absolute top-0 h-full w-px bg-gray-600"
              style={{ left: `${dayCenter(hoverIndex, count)}%` }}
            />
          )}
          <EndDot value={(hovered ?? latest).meanReversionScore} x={dayCenter(hoverIndex ?? count - 1, count)} faint />
          <EndDot value={(hovered ?? latest).trendScore} x={dayCenter(hoverIndex ?? count - 1, count)} />

          <div aria-hidden="true" className="hidden text-[13px] tabular-nums @min-[560px]:block">
            <EndLabel top={meanReversionLabel} className="text-gray-600">
              평균회귀 {formatScore(latest.meanReversionScore)}
            </EndLabel>
            <EndLabel top={trendLabel} className="font-semibold text-gray-900">
              추세추종 {formatScore(latest.trendScore)}
            </EndLabel>
          </div>

          {hoverIndex != null && hovered && (
            <div
              aria-hidden="true"
              className="pointer-events-none absolute top-2 z-10 rounded-lg bg-gray-900 px-3 py-1.5 text-xs tabular-nums text-white"
              style={{
                width: TOOLTIP_WIDTH,
                // 가리킨 날의 반대쪽에 띄워 선을 가리지 않는다.
                ...(hoverIndex < count / 2
                  ? { left: `calc(${dayCenter(hoverIndex, count)}% + 10px)` }
                  : { right: `calc(${100 - dayCenter(hoverIndex, count)}% + 10px)` }),
              }}
            >
              <p className="font-semibold">
                {formatScoreDate(hovered.scoreDate)} {hovered.quadrant ?? '상태 없음'}
              </p>
              <p>
                추세추종 {formatScore(hovered.trendScore)}, 평균회귀 {formatScore(hovered.meanReversionScore)}
              </p>
            </div>
          )}
        </div>

        <div aria-hidden="true" className="flex h-[5px]">
          {runs.map(({ quadrant, start, length }) => (
            <span
              key={start}
              className="border-r border-page last:border-0"
              style={{
                width: `${(length / count) * 100}%`,
                backgroundColor: quadrant ? QUADRANT_LINE_COLORS[quadrant] : undefined,
              }}
            />
          ))}
        </div>
        <div className="mt-1.5 flex justify-between text-xs text-gray-600">
          <span>{formatScoreDate(points[0].scoreDate)}</span>
          <span>{formatScoreDate(latest.scoreDate)}</span>
        </div>
      </div>
    </section>
  )
}

/** 두 이름표의 세로 위치(%). 값이 비슷하면 가운데를 기준으로 벌린다. */
function spreadLabels(first: number | null, second: number | null): [number | null, number | null] {
  if (first == null || second == null || Math.abs(first - second) >= LABEL_GAP) {
    return [first == null ? null : 100 - first, second == null ? null : 100 - second]
  }
  const half = LABEL_GAP / 2
  const middle = Math.min(100 - half, Math.max(half, 100 - (first + second) / 2))
  return first >= second ? [middle - half, middle + half] : [middle + half, middle - half]
}

function EndDot({ value, x, faint = false }: { value: number | null; x: number; faint?: boolean }) {
  if (value == null) return null
  return (
    <span
      aria-hidden="true"
      className={`pointer-events-none absolute -translate-x-1/2 -translate-y-1/2 rounded-full ${
        faint ? 'h-2 w-2 bg-gray-600' : 'h-[9px] w-[9px] bg-gray-900'
      }`}
      style={{ left: `${x}%`, top: `${100 - value}%` }}
    />
  )
}

function EndLabel({ top, className, children }: { top: number | null; className: string; children: React.ReactNode }) {
  if (top == null) return null
  return (
    <span
      className={`absolute left-full ml-3 -translate-y-1/2 whitespace-nowrap ${className}`}
      style={{ top: `${top}%` }}
    >
      {children}
    </span>
  )
}
