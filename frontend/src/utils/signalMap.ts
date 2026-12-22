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
// 지도 네 귀퉁이의 구역 이름이 차지하는 위아래 높이. 관심종목 이름은 이 안으로 들어가지 않는다.
const CORNER_TEXT_HEIGHT = 24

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

const LABEL_SIDES = ['right', 'left', 'topRight', 'topLeft', 'bottomRight', 'bottomLeft'] as const
export type LabelSide = (typeof LABEL_SIDES)[number]

export interface PlacedLabel {
  code: string
  name: string
  side: LabelSide
}

interface LabelBox {
  left: number
  right: number
  top: number
  bottom: number
}

function labelBox({ name, x, y }: PlacedPoint, side: LabelSide): LabelBox {
  const width = estimateLabelWidth(name)
  const beside = side === 'right' || side === 'left'
  const toRight = side === 'right' || side === 'topRight' || side === 'bottomRight'
  const gap = beside ? LABEL_GAP : 0
  const left = toRight ? x + gap : x - gap - width
  const top = beside ? y - LABEL_HEIGHT / 2 : side.startsWith('top') ? y - LABEL_GAP - LABEL_HEIGHT : y + LABEL_GAP
  return { left, right: left + width, top, bottom: top + LABEL_HEIGHT }
}

function overlaps(a: LabelBox, b: LabelBox): boolean {
  return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
}

// 이름을 생략하는 것이 가운데 선에 걸치는 것보다 항상 나쁘다.
const OMIT_COST = 100

/**
 * 앞에 있는 종목부터 limit개까지 이름을 붙인다. 지도를 벗어나거나 다른 이름·관심종목 점을 가리는 자리는 쓰지 않는다.
 * 하나씩 차례로 자리를 정하면 앞 이름이 뒤 이름의 유일한 자리를 차지할 수 있어, 전체 배치를 견줘 생략이 가장 적은 것을 고른다.
 */
export function placeLabels(markers: PlacedPoint[], size: MapSize, limit: number): PlacedLabel[] {
  const targets = markers.slice(0, limit)
  const options = targets.map((marker) =>
    LABEL_SIDES.map((side) => {
      const box = labelBox(marker, side)
      const crossesCenter =
        (box.left <= size.width / 2 && box.right >= size.width / 2) ||
        (box.top <= size.height / 2 && box.bottom >= size.height / 2)
      return { side, box, cost: crossesCenter ? 1 : 0 }
    })
      .filter(
        ({ box }) =>
          box.left >= 0 &&
          box.right <= size.width &&
          box.top >= CORNER_TEXT_HEIGHT &&
          box.bottom <= size.height - CORNER_TEXT_HEIGHT &&
          !markers.some(
            (other) =>
              other !== marker &&
              other.x > box.left - MARKER_RADIUS &&
              other.x < box.right + MARKER_RADIUS &&
              other.y > box.top - MARKER_RADIUS &&
              other.y < box.bottom + MARKER_RADIUS,
          ),
      )
      .sort((a, b) => a.cost - b.cost),
  )
  // index번째부터 끝까지 아무리 잘 놓아도 드는 비용. 이미 찾은 배치보다 나아질 수 없는 갈래를 버리는 데 쓴다.
  const minCostFrom = options.map((_, index) =>
    options.slice(index).reduce((sum, choices) => sum + (choices[0]?.cost ?? OMIT_COST), 0),
  )

  type Choice = (typeof options)[number][number] | null
  let best: Choice[] = []
  let bestCost = Infinity
  function search(chosen: Choice[], cost: number) {
    const index = chosen.length
    if (cost + (minCostFrom[index] ?? 0) >= bestCost) return
    if (index === options.length) {
      best = chosen
      bestCost = cost
      return
    }
    for (const option of options[index]) {
      if (chosen.some((other) => other && overlaps(other.box, option.box))) continue
      search([...chosen, option], cost + option.cost)
    }
    search([...chosen, null], cost + OMIT_COST)
  }
  search([], 0)

  return targets.flatMap(({ code, name }, index) => {
    const choice = best[index]
    return choice ? [{ code, name, side: choice.side }] : []
  })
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
