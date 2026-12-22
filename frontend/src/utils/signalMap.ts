import type { ScoreMapPoint, ScoreMapQuadrant } from '../types/score'

export interface MapSize {
  width: number
  height: number
}

export interface PlacedPoint {
  code: string
  name: string
  trendScore: number
  meanReversionScore: number
  quadrant: string
  x: number
  y: number
}

const EDGE = 10
const LABEL_HEIGHT = 20
const LABEL_GAP = 10
const MARKER_RADIUS = 6

// 좁은 화면은 구역 이름 아래에 종목 수까지 적어 위아래 여백이 더 필요하다. 점은 이 여백 안쪽에만 찍혀 글자와 겹치지 않는다.
export function mapPadding(compact: boolean): number {
  return compact ? 46 : 34
}

// 가로는 추세추종(오른쪽이 상승추세), 세로는 평균회귀(위가 눌림). 50점이 정확히 지도 한가운데에 온다.
export function placePoints(quadrants: ScoreMapQuadrant[], size: MapSize, padding: number): PlacedPoint[] {
  return quadrants.flatMap(({ quadrant, points }) =>
    points.map(([code, name, trendScore, meanReversionScore]: ScoreMapPoint) => ({
      code,
      name,
      trendScore,
      meanReversionScore,
      quadrant,
      x: EDGE + (trendScore / 100) * (size.width - EDGE * 2),
      y: size.height - padding - (meanReversionScore / 100) * (size.height - padding * 2),
    })),
  )
}

export function nearestPoint(points: PlacedPoint[], x: number, y: number, maxDistance: number): PlacedPoint | null {
  let nearest: PlacedPoint | null = null
  let best = maxDistance
  for (const point of points) {
    const distance = Math.hypot(point.x - x, point.y - y)
    if (distance <= best) {
      best = distance
      nearest = point
    }
  }
  return nearest
}

function estimateLabelWidth(name: string): number {
  return [...name].reduce((width, char) => width + (char.charCodeAt(0) > 127 ? 12 : 7.4), 10)
}

export interface PlacedLabel {
  code: string
  name: string
  // 오른쪽에 자리가 없으면 점의 왼쪽에 붙인다.
  side: 'left' | 'right'
}

// 앞에 있는 종목부터 이름을 붙이고, 이미 놓인 이름이나 다른 관심종목 점과 겹치면 그 이름은 생략한다(점은 그대로 보인다).
export function placeLabels(markers: PlacedPoint[], width: number, limit: number): PlacedLabel[] {
  const boxes: { left: number; right: number; top: number }[] = []
  const labels: PlacedLabel[] = []
  for (const marker of markers) {
    if (labels.length >= limit) break
    const labelWidth = estimateLabelWidth(marker.name)
    const side = marker.x + LABEL_GAP + labelWidth > width ? 'left' : 'right'
    const left = side === 'left' ? marker.x - LABEL_GAP - labelWidth : marker.x + LABEL_GAP
    const box = { left, right: left + labelWidth, top: marker.y - LABEL_HEIGHT / 2 }
    const overlapsLabel = boxes.some(
      (other) => box.left < other.right && other.left < box.right && Math.abs(box.top - other.top) < LABEL_HEIGHT,
    )
    const coversMarker = markers.some(
      (other) =>
        other !== marker &&
        other.x > box.left - MARKER_RADIUS &&
        other.x < box.right + MARKER_RADIUS &&
        Math.abs(other.y - marker.y) < LABEL_HEIGHT / 2 + MARKER_RADIUS,
    )
    if (overlapsLabel || coversMarker) continue
    boxes.push(box)
    labels.push({ code: marker.code, name: marker.name, side })
  }
  return labels
}

export function signalMapTitle(quadrants: ScoreMapQuadrant[]): string | null {
  const total = quadrants.reduce((sum, { count }) => sum + count, 0)
  if (total === 0) return null
  const top = Math.max(...quadrants.map(({ count }) => count))
  const leaders = quadrants.filter(({ count }) => count === top).map(({ quadrant }) => `‘${quadrant}’`)
  const prefix = `${total.toLocaleString('ko-KR')}종목 중`
  return leaders.length === 1
    ? `${prefix} ${top.toLocaleString('ko-KR')}종목이 ${leaders[0]} 상태입니다`
    : `${prefix} ${leaders.join(', ')} 상태가 ${top.toLocaleString('ko-KR')}종목씩 가장 많습니다`
}

export function formatCountChange(change: number | null): string | null {
  if (change == null) return null
  if (change === 0) return '변화 없음'
  return `${Math.abs(change).toLocaleString('ko-KR')} ${change > 0 ? '늘었음' : '줄었음'}`
}
