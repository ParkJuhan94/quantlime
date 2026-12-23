import { useEffect, useMemo, useRef, useState, type PointerEvent } from 'react'
import { useTheme } from '../../hooks/useTheme'
import type { ScoreMapQuadrant } from '../../types/score'
import { QUADRANT_COLOR_VARS, QUADRANT_DOT_STYLES } from '../../utils/quadrantStyle'
import {
  nearestPoint,
  placeLabels,
  placePoints,
  type LabelSide,
  type MapSize,
  type PlacedPoint,
} from '../../utils/signalMap'

const HOVER_DISTANCE = 12
// 지도가 이보다 좁으면(휴대폰) 점을 줄이고 관심종목 이름을 생략한다.
const COMPACT_WIDTH = 440
// 강조한 종목의 이름이 오른쪽 끝에서 잘리지 않게 왼쪽으로 붙이기 시작하는 거리.
const NAME_ROOM = 130
const MAX_LABELS = 8
const TOOLTIP_WIDTH = 180

// 구역이 지도에서 놓이는 자리.
const CORNERS: Record<string, string> = {
  '상승추세 눌림목': 'right-0 top-0',
  '추세 연장·과열': 'right-0 bottom-0',
  '낙폭과대·위험': 'left-0 top-0',
  '하락추세 반등실패': 'left-0 bottom-0',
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

const AXIS_TEXT = 'absolute rounded bg-page/80 px-0.5 text-xs leading-4 text-gray-600'
const NAME_TAG = 'absolute whitespace-nowrap rounded-md bg-page/90 px-1.5 text-xs font-semibold leading-5 text-gray-900'
const RING = 'absolute h-3 w-3 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-gray-900'

/**
 * 종목이 해외 기준 3,800개가 넘어 점은 canvas 하나에 그리고, 글자·관심종목·누르는 영역만 DOM으로 얹는다.
 * 점이 빽빽해 종목 하나를 정확히 누르기 어려우므로 누르면 항상 구역 선택이고, 종목 이동은 옆 목록이 맡는다.
 */
export function SignalMapPlot({
  quadrants,
  selectedQuadrant,
  onSelectQuadrant,
  highlightedCode,
  watchlistCodes,
}: {
  quadrants: ScoreMapQuadrant[]
  selectedQuadrant: string | null
  onSelectQuadrant: (quadrant: string) => void
  highlightedCode: string | null
  watchlistCodes: Set<string>
}) {
  const { theme } = useTheme()
  const rootRef = useRef<HTMLDivElement>(null)
  const canvasRef = useRef<HTMLCanvasElement>(null)
  const [size, setSize] = useState<MapSize>({ width: 0, height: 0 })
  const [hovered, setHovered] = useState<PlacedPoint | null>(null)
  const compact = size.width < COMPACT_WIDTH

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

  const points = useMemo(() => placePoints(quadrants, size), [quadrants, size])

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
    const radius = (dense ? 2 : 3) * (compact ? 0.77 : 1)
    const styles = getComputedStyle(canvas)
    for (const { quadrant } of quadrants) {
      context.fillStyle = styles.getPropertyValue(QUADRANT_COLOR_VARS[quadrant])
      context.globalAlpha = selectedQuadrant && quadrant !== selectedQuadrant ? 0.2 : dense ? 0.5 : 0.72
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

  const highlighted = highlightedCode ? points.find(({ code }) => code === highlightedCode) : undefined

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
      className="relative h-[290px] @min-[400px]:h-[clamp(320px,calc(100dvh-380px),520px)]"
    >
      <div className="absolute left-1/2 top-0 h-full w-px bg-gray-400" />
      <div className="absolute left-0 top-1/2 h-px w-full bg-gray-400" />
      <canvas ref={canvasRef} aria-hidden="true" className="absolute inset-0 h-full w-full" />
      <span className={`${AXIS_TEXT} left-1/2 top-0 ml-1.5`}>눌림</span>
      <span className={`${AXIS_TEXT} bottom-0 right-1/2 mr-1.5`}>과열</span>
      <span className={`${AXIS_TEXT} bottom-1/2 left-0 mb-1`}>하락추세</span>
      <span className={`${AXIS_TEXT} bottom-1/2 right-0 mb-1`}>상승추세</span>

      <div aria-hidden="true">
        {markers.map((marker) => {
          const side = labelSides.get(marker.code)
          return (
            side && (
              <span
                key={marker.code}
                className={`${NAME_TAG} ${LABEL_POSITIONS[side]}`}
                style={{ left: marker.x, top: marker.y }}
              >
                {marker.name}
              </span>
            )
          )
        })}
        {markers.map((marker) => (
          <span
            key={marker.code}
            className={`${RING} ${QUADRANT_DOT_STYLES[marker.quadrant]}`}
            style={{ left: marker.x, top: marker.y }}
          />
        ))}
      </div>

      {highlighted && (
        <div aria-hidden="true">
          <span
            className={`${RING} ${QUADRANT_DOT_STYLES[highlighted.quadrant]}`}
            style={{ left: highlighted.x, top: highlighted.y }}
          />
          <span
            className={`${NAME_TAG} ${highlighted.x > size.width - NAME_ROOM ? LABEL_POSITIONS.left : LABEL_POSITIONS.right}`}
            style={{ left: highlighted.x, top: highlighted.y }}
          >
            {highlighted.name}
          </span>
        </div>
      )}

      {quadrants.map(({ quadrant }) => (
        // 위아래 구역 버튼과 같은 동작이라 마우스·터치만 받고, 키보드와 화면 낭독기에는 드러내지 않는다.
        <button
          key={quadrant}
          type="button"
          onClick={() => onSelectQuadrant(quadrant)}
          aria-hidden="true"
          tabIndex={-1}
          className={`absolute h-1/2 w-1/2 ${CORNERS[quadrant]}`}
        />
      ))}

      {hovered && (
        <div aria-hidden="true" className="pointer-events-none">
          <span
            className={`${RING} ${QUADRANT_DOT_STYLES[hovered.quadrant]}`}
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
