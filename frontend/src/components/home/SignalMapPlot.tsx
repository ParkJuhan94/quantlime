import { useEffect, useMemo, useRef, useState, type PointerEvent } from 'react'
import type { ScoreMapQuadrant } from '../../types/score'
import { QUADRANT_DOT_STYLES } from '../../utils/quadrantStyle'
import {
  nearestPoint,
  placeLabels,
  placePoints,
  type LabelSide,
  type MapSize,
  type PlacedPoint,
} from '../../utils/signalMap'
import { QuadrantPanel } from './QuadrantPanel'
import { QuadrantPoints } from './QuadrantPoints'

const HOVER_DISTANCE = 12
// 지도가 이보다 좁으면(휴대폰) 점을 줄이고 관심종목 이름을 생략한다.
const COMPACT_WIDTH = 440
// 강조한 종목의 이름이 오른쪽 끝에서 잘리지 않게 왼쪽으로 붙이기 시작하는 거리.
const NAME_ROOM = 130
const MAX_LABELS = 8
const TOOLTIP_WIDTH = 180
// 렌더마다 새 배열이 생기면 점을 다시 그린다.
const NO_POINTS: PlacedPoint[] = []

// 가리키거나 고른 구역이 커지는 배율.
const LIFT_SCALE = 1.02

// 지도 왼쪽 위부터 가로로. 구역마다 가운데를 기준으로 바깥쪽으로만 커지게 해, 옆 구역의 점을 덮지 않는다.
const QUADRANTS = [
  {
    name: '낙폭과대·위험',
    panel: 'rounded-tl-xl origin-bottom-right',
    axes: [{ text: '하락추세', position: 'bottom-1/2 left-0 mb-2 ml-2' }],
  },
  {
    name: '상승추세 눌림목',
    panel: 'rounded-tr-xl origin-bottom-left',
    axes: [
      { text: '눌림', position: 'left-1/2 top-0 ml-2.5' },
      { text: '상승추세', position: 'bottom-1/2 right-0 mb-2 mr-2' },
    ],
  },
  {
    name: '하락추세 반등실패',
    panel: 'rounded-bl-xl origin-top-right',
    axes: [{ text: '과열', position: 'bottom-0 right-1/2 mr-2.5' }],
  },
  { name: '추세 연장·과열', panel: 'rounded-br-xl origin-top-left', axes: [] },
]

// 관심종목 이름이 점에서 10px 떨어져 놓이는 자리.
const LABEL_POSITIONS: Record<LabelSide, string> = {
  right: 'translate-x-2.5 -translate-y-1/2',
  left: '-translate-x-[calc(100%+10px)] -translate-y-1/2',
  topRight: '-translate-y-[calc(100%+10px)]',
  topLeft: '-translate-x-full -translate-y-[calc(100%+10px)]',
  bottomRight: 'translate-y-2.5',
  bottomLeft: '-translate-x-full translate-y-2.5',
}

const AXIS_TEXT = 'absolute rounded bg-white/80 px-0.5 text-xs leading-4 text-gray-600'
const NAME_TAG =
  'absolute whitespace-nowrap rounded-md bg-white/90 px-1.5 text-xs font-semibold leading-5 text-gray-900'
const LIFT_TRANSITION = 'transition-[scale] duration-150 ease-out motion-reduce:transition-none'
const RING = 'absolute h-3 w-3 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-gray-900'

/**
 * 종목이 해외 기준 3,800개가 넘어 점은 canvas에 그리고, 글자·관심종목만 DOM으로 얹는다.
 * 점이 빽빽해 종목 하나를 정확히 누르기 어려우므로 누르면 항상 구역 선택이고, 종목 이동은 옆 목록이 맡는다.
 * 구역의 바탕(버튼)과 그 위의 점·이름은 층이 나뉘어 있다. 이름이 옆 구역까지 넘어가도 바탕에 가리지 않게 하려는 것이라, 두 층을
 * 같은 배율로 함께 키운다.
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
  const plotRef = useRef<HTMLDivElement>(null)
  const [size, setSize] = useState<MapSize>({ width: 0, height: 0 })
  const [hoveredQuadrant, setHoveredQuadrant] = useState<string | null>(null)
  const [hoveredPoint, setHoveredPoint] = useState<PlacedPoint | null>(null)
  const compact = size.width < COMPACT_WIDTH

  useEffect(() => {
    const plot = plotRef.current
    if (!plot) return
    const observer = new ResizeObserver(([entry]) => {
      setSize({ width: entry.contentRect.width, height: entry.contentRect.height })
      setHoveredPoint(null)
    })
    observer.observe(plot)
    return () => observer.disconnect()
  }, [])

  const points = useMemo(() => placePoints(quadrants, size), [quadrants, size])
  const pointsByQuadrant = useMemo(
    () => new Map(QUADRANTS.map(({ name }) => [name, points.filter(({ quadrant }) => quadrant === name)])),
    [points],
  )
  // 종목이 많은 해외는 점을 줄여야 뭉개지지 않는다.
  const dense = points.length > 2000
  const radius = (dense ? 2 : 3) * (compact ? 0.77 : 1)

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
    const plot = plotRef.current
    if (event.pointerType !== 'mouse' || !plot) return
    const box = plot.getBoundingClientRect()
    const fromCenterX = event.clientX - box.left - box.width / 2
    const fromCenterY = event.clientY - box.top - box.height / 2
    const quadrant = QUADRANTS[(fromCenterY > 0 ? 2 : 0) + (fromCenterX > 0 ? 1 : 0)].name
    const quadrantPoints = pointsByQuadrant.get(quadrant)
    setHoveredQuadrant(quadrants.length > 0 ? quadrant : null)
    // 가리킨 구역은 가운데에서부터 커져 있으므로, 그만큼 되돌린 자리에서 가까운 점을 찾는다.
    setHoveredPoint(
      nearestPoint(
        quadrantPoints ?? [],
        size.width / 2 + fromCenterX / LIFT_SCALE,
        size.height / 2 + fromCenterY / LIFT_SCALE,
        HOVER_DISTANCE,
      ),
    )
  }

  function clearHover() {
    setHoveredQuadrant(null)
    setHoveredPoint(null)
  }

  const scaleOf = (name: string) => ({ scale: name === hoveredQuadrant || name === selectedQuadrant ? LIFT_SCALE : 1 })

  return (
    <div
      onPointerMove={handlePointerMove}
      onPointerLeave={clearHover}
      className="relative h-[430px] [--head:64px] @min-[400px]:h-[clamp(480px,calc(100dvh-248px),680px)] @min-[460px]:[--head:76px]"
    >
      <div className="grid h-full grid-cols-2 grid-rows-2 gap-px">
        {QUADRANTS.map(({ name, panel }, index) => (
          <QuadrantPanel
            key={name}
            name={name}
            item={quadrants.find(({ quadrant }) => quadrant === name)}
            atBottom={index > 1}
            selected={name === selectedQuadrant}
            onSelect={onSelectQuadrant}
            className={`${panel} ${LIFT_TRANSITION}`}
            style={scaleOf(name)}
          />
        ))}
      </div>

      <div
        ref={plotRef}
        aria-hidden="true"
        className="pointer-events-none absolute inset-x-0 bottom-[var(--head)] top-[var(--head)] z-2"
      >
        {QUADRANTS.map(({ name, axes }) => (
          <div
            key={name}
            className={`absolute inset-0 ${LIFT_TRANSITION} ${name === hoveredQuadrant ? 'z-1' : ''}`}
            style={scaleOf(name)}
          >
            <QuadrantPoints
              quadrant={name}
              points={pointsByQuadrant.get(name) ?? NO_POINTS}
              size={size}
              radius={radius}
              opacity={dense ? 0.5 : 0.72}
            />
            {axes.map(({ text, position }) => (
              <span key={text} className={`${AXIS_TEXT} ${position}`}>
                {text}
              </span>
            ))}
            {markers.map((marker) => {
              const side = marker.quadrant === name && labelSides.get(marker.code)
              return side && <NameTag key={marker.code} point={marker} side={side} />
            })}
            {markers.map((marker) => marker.quadrant === name && <Ring key={marker.code} point={marker} />)}
            {highlighted?.quadrant === name && (
              <>
                <Ring point={highlighted} />
                <NameTag point={highlighted} side={highlighted.x > size.width - NAME_ROOM ? 'left' : 'right'} />
              </>
            )}
            {hoveredPoint?.quadrant === name && (
              <>
                <Ring point={hoveredPoint} />
                <PointTooltip point={hoveredPoint} size={size} />
              </>
            )}
          </div>
        ))}
      </div>
    </div>
  )
}

function Ring({ point }: { point: PlacedPoint }) {
  return <span className={`${RING} ${QUADRANT_DOT_STYLES[point.quadrant]}`} style={{ left: point.x, top: point.y }} />
}

function NameTag({ point, side }: { point: PlacedPoint; side: LabelSide }) {
  return (
    <span className={`${NAME_TAG} ${LABEL_POSITIONS[side]}`} style={{ left: point.x, top: point.y }}>
      {point.name}
    </span>
  )
}

function PointTooltip({ point, size }: { point: PlacedPoint; size: MapSize }) {
  return (
    <div
      className="absolute rounded-lg bg-gray-900 px-3 py-1.5 text-xs text-white"
      style={{
        maxWidth: TOOLTIP_WIDTH,
        left: Math.max(4, Math.min(point.x + 12, size.width - TOOLTIP_WIDTH - 4)),
        ...(point.y > size.height / 2 ? { bottom: size.height - point.y + 10 } : { top: point.y + 10 }),
      }}
    >
      <p className="truncate font-semibold">{point.name}</p>
      <p className="whitespace-nowrap tabular-nums">
        추세추종 {point.trendScore.toFixed(1)} · 평균회귀 {point.meanReversionScore.toFixed(1)}
      </p>
    </div>
  )
}
