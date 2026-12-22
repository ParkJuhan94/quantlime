import { useEffect, useMemo, useRef, useState, type PointerEvent } from 'react'
import { useTheme } from '../../hooks/useTheme'
import type { ScoreMapQuadrant } from '../../types/score'
import { QUADRANT_COLOR_VARS, QUADRANT_DOT_STYLES } from '../../utils/quadrantStyle'
import {
  formatCountChange,
  mapPadding,
  nearestPoint,
  placeLabels,
  placePoints,
  type LabelSide,
  type MapSize,
  type PlacedPoint,
} from '../../utils/signalMap'

const HOVER_DISTANCE = 12
const MAX_LABELS = 8
const TOOLTIP_WIDTH = 180

// 구역이 지도에서 놓이는 자리.
const CORNERS: Record<string, { box: string; text: string }> = {
  '상승추세 눌림목': { box: 'right-0 top-0', text: 'items-end justify-start text-right' },
  '추세 연장·과열': { box: 'right-0 bottom-0', text: 'items-end justify-end text-right' },
  '낙폭과대·위험': { box: 'left-0 top-0', text: 'items-start justify-start text-left' },
  '하락추세 반등실패': { box: 'left-0 bottom-0', text: 'items-start justify-end text-left' },
}

// 관심종목 이름이 점에서 10px 떨어져 놓이는 자리.
const LABEL_POSITIONS: Record<LabelSide, string> = {
  right: 'translate-x-2.5 -translate-y-1/2',
  left: '-translate-x-[calc(100%+10px)] -translate-y-1/2',
  topRight: '-translate-y-[calc(100%+10px)]',
  topLeft: '-translate-x-full -translate-y-[calc(100%+10px)]',
  bottomRight: 'translate-y-2.5',
  bottomLeft: '-translate-x-full translate-y-2.5',
}

/**
 * 종목이 해외 기준 3,800개가 넘어 점은 canvas 하나에 그리고, 글자·관심종목·누르는 영역만 DOM으로 얹는다.
 * 점이 빽빽해 종목 하나를 정확히 누르기 어려우므로 누르면 항상 구역 선택이고, 종목 이동은 아래 랭킹이 맡는다.
 */
export function SignalMapPlot({
  quadrants,
  compact,
  selectedQuadrant,
  onSelectQuadrant,
  watchlistCodes,
}: {
  quadrants: ScoreMapQuadrant[]
  compact: boolean
  selectedQuadrant: string | null
  onSelectQuadrant: (quadrant: string) => void
  watchlistCodes: Set<string>
}) {
  const { theme } = useTheme()
  const rootRef = useRef<HTMLDivElement>(null)
  const canvasRef = useRef<HTMLCanvasElement>(null)
  const [size, setSize] = useState<MapSize>({ width: 0, height: 0 })
  const [hovered, setHovered] = useState<PlacedPoint | null>(null)

  useEffect(() => {
    const root = rootRef.current
    if (!root) return
    const observer = new ResizeObserver(([entry]) => {
      setSize({ width: entry.contentRect.width, height: entry.contentRect.height })
      setHovered(null)
    })
    observer.observe(root)
    return () => observer.disconnect()
  }, [])

  const points = useMemo(() => placePoints(quadrants, size, mapPadding(compact)), [quadrants, size, compact])

  useEffect(() => {
    const canvas = canvasRef.current
    const context = canvas?.getContext('2d')
    if (!canvas || !context || size.width === 0) return
    const ratio = window.devicePixelRatio || 1
    canvas.width = Math.round(size.width * ratio)
    canvas.height = Math.round(size.height * ratio)
    context.scale(ratio, ratio)

    // 종목이 많은 해외는 점을 줄여야 뭉개지지 않는다.
    const dense = points.length > 2000
    const radius = (dense ? 2.3 : 3.2) * (compact ? 0.75 : 1)
    const styles = getComputedStyle(canvas)
    for (const { quadrant } of quadrants) {
      context.fillStyle = styles.getPropertyValue(QUADRANT_COLOR_VARS[quadrant])
      context.globalAlpha = selectedQuadrant && quadrant !== selectedQuadrant ? 0.12 : dense ? 0.5 : 0.62
      for (const point of points) {
        if (point.quadrant !== quadrant) continue
        context.beginPath()
        context.arc(point.x, point.y, radius, 0, Math.PI * 2)
        context.fill()
      }
    }
    // theme은 값으로 쓰지 않지만, 바뀌면 CSS 변수의 색이 달라져 다시 그려야 한다.
  }, [points, quadrants, size, compact, selectedQuadrant, theme])

  const markers = useMemo(() => {
    const byCode = new Map(points.map((point) => [point.code, point]))
    return [...watchlistCodes].flatMap((code) => byCode.get(code) ?? [])
  }, [points, watchlistCodes])
  const labelSides = useMemo(
    () => new Map(compact ? [] : placeLabels(markers, size, MAX_LABELS).map(({ code, side }) => [code, side] as const)),
    [markers, size, compact],
  )

  function handlePointerMove(event: PointerEvent<HTMLDivElement>) {
    if (event.pointerType !== 'mouse') return
    const box = event.currentTarget.getBoundingClientRect()
    setHovered(nearestPoint(points, event.clientX - box.left, event.clientY - box.top, HOVER_DISTANCE))
  }

  return (
    <div
      ref={rootRef}
      onPointerMove={handlePointerMove}
      onPointerLeave={() => setHovered(null)}
      className="relative h-[300px] overflow-hidden rounded-xl bg-gray-50 @2xl:h-[340px]"
    >
      {selectedQuadrant && (
        <div className={`absolute h-1/2 w-1/2 rounded-xl bg-white ${CORNERS[selectedQuadrant].box}`} />
      )}
      <div className="absolute left-1/2 top-0 h-full w-px bg-gray-300" />
      <div className="absolute left-0 top-1/2 h-px w-full bg-gray-300" />
      <canvas ref={canvasRef} aria-hidden="true" className="absolute inset-0 h-full w-full" />

      <div aria-hidden="true">
        {markers.map((marker) => {
          const side = labelSides.get(marker.code)
          return (
            side && (
              <span
                key={marker.code}
                className={`absolute whitespace-nowrap rounded-md bg-white/90 px-1.5 text-xs font-semibold leading-5 text-gray-900 ${LABEL_POSITIONS[side]}`}
                style={{ left: marker.x, top: marker.y }}
              >
                {marker.name}
              </span>
            )
          )
        })}
        {/* 가운데 선과 이름표가 선택 테두리를 끊지 않게 그 위에 그린다. */}
        {selectedQuadrant && (
          <div className={`absolute h-1/2 w-1/2 rounded-xl border border-gray-900 ${CORNERS[selectedQuadrant].box}`} />
        )}
        {markers.map((marker) => (
          <span
            key={marker.code}
            className={`absolute h-3 w-3 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-gray-900 ${QUADRANT_DOT_STYLES[marker.quadrant]}`}
            style={{ left: marker.x, top: marker.y }}
          />
        ))}
      </div>

      {quadrants.map(({ quadrant, count, change }) => (
        // 넓은 화면은 오른쪽 목록이 같은 버튼이라, 키보드와 화면 낭독기에는 한쪽만 드러낸다.
        <button
          key={quadrant}
          type="button"
          onClick={() => onSelectQuadrant(quadrant)}
          aria-pressed={selectedQuadrant === quadrant}
          aria-hidden={!compact}
          tabIndex={compact ? undefined : -1}
          className={`absolute flex h-1/2 w-1/2 flex-col rounded-xl px-3 py-2 text-xs focus-visible:-outline-offset-2 ${CORNERS[quadrant].box} ${CORNERS[quadrant].text}`}
        >
          <span className="font-semibold text-gray-700">{quadrant}</span>
          {compact && (
            <span className="text-gray-500">
              <span className="font-bold tabular-nums text-gray-900">{count.toLocaleString('ko-KR')}</span>
              <span className="sr-only">종목</span>
              {change != null && ` · ${formatCountChange(change)}`}
            </span>
          )}
        </button>
      ))}

      {hovered && (
        <div aria-hidden="true" className="pointer-events-none">
          <span
            className={`absolute h-3 w-3 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-gray-900 ${QUADRANT_DOT_STYLES[hovered.quadrant]}`}
            style={{ left: hovered.x, top: hovered.y }}
          />
          <div
            className="absolute rounded-lg bg-gray-900 px-3 py-1.5 text-xs text-white"
            style={{
              maxWidth: TOOLTIP_WIDTH,
              left: Math.max(4, Math.min(hovered.x + 12, size.width - TOOLTIP_WIDTH - 4)),
              ...(hovered.y > size.height / 2 ? { bottom: size.height - hovered.y + 10 } : { top: hovered.y + 10 }),
            }}
          >
            <p className="truncate font-semibold">{hovered.name}</p>
            <p className="whitespace-nowrap tabular-nums">
              추세추종 {hovered.trendScore.toFixed(1)} · 평균회귀 {hovered.meanReversionScore.toFixed(1)}
            </p>
          </div>
        </div>
      )}
    </div>
  )
}
