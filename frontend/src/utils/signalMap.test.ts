import { describe, expect, it } from 'vitest'
import type { ScoreMapPoint, ScoreMapQuadrant } from '../types/score'
import {
  formatCountChange,
  nearestPoint,
  placeLabels,
  placePoints,
  signalMapTitle,
  type PlacedPoint,
} from './signalMap'

function group(quadrant: string, count: number, points: ScoreMapPoint[] = []): ScoreMapQuadrant {
  return { quadrant, count, change: null, points }
}

function marker(code: string, name: string, x: number, y: number): PlacedPoint {
  return { code, name, x, y, trendScore: 0, meanReversionScore: 0, quadrant: '추세 연장·과열' }
}

describe('placePoints', () => {
  const size = { width: 220, height: 300 }

  it('50점은 한가운데, 0점과 100점은 글자 자리를 뺀 안쪽 끝에 놓는다', () => {
    const placed = placePoints(
      [
        group('상승추세 눌림목', 3, [
          ['A', '가운데', 50, 50],
          ['B', '왼쪽 아래', 0, 0],
          ['C', '오른쪽 위', 100, 100],
        ]),
      ],
      size,
      46,
    )
    expect(placed.map(({ x, y }) => [x, y])).toEqual([
      [110, 150],
      [10, 254],
      [210, 46],
    ])
  })

  it('반올림된 점수로 다시 계산하지 않고 서버가 묶어 준 사분면을 쓴다', () => {
    const placed = placePoints([group('상승추세 눌림목', 1, [['A', '경계', 50, 72.3]])], size, 46)
    expect(placed[0].quadrant).toBe('상승추세 눌림목')
  })
})

describe('nearestPoint', () => {
  const points = [marker('A', '가', 100, 100), marker('B', '나', 106, 100)]

  it('범위 안에서 가장 가까운 종목을 고른다', () => {
    expect(nearestPoint(points, 105, 100, 12)?.code).toBe('B')
    expect(nearestPoint(points, 90, 100, 12)?.code).toBe('A')
  })

  it('거리가 한도와 같으면 고르고, 넘으면 고르지 않는다', () => {
    expect(nearestPoint(points, 88, 100, 12)?.code).toBe('A')
    expect(nearestPoint(points, 87, 100, 12)).toBeNull()
    expect(nearestPoint([], 0, 0, 12)).toBeNull()
  })
})

describe('placeLabels', () => {
  it('오른쪽에 자리가 없으면 왼쪽에 붙인다', () => {
    const labels = placeLabels([marker('A', '삼성전자', 100, 50), marker('B', '현대차', 390, 150)], 400, 8)
    expect(labels.map(({ code, side }) => [code, side])).toEqual([
      ['A', 'right'],
      ['B', 'left'],
    ])
  })

  it('먼저 놓인 이름과 겹치는 이름은 생략한다', () => {
    const labels = placeLabels([marker('A', '삼성전자', 100, 50), marker('B', '셀트리온', 95, 62)], 400, 8)
    expect(labels.map(({ code }) => code)).toEqual(['A'])
  })

  it('다른 관심종목 점을 가리는 이름은 생략한다', () => {
    const labels = placeLabels([marker('A', '삼성전자', 100, 50), marker('B', '셀트리온', 130, 52)], 400, 8)
    expect(labels.map(({ code }) => code)).toEqual(['B'])
  })

  it('정해진 개수까지만 붙인다', () => {
    const markers = Array.from({ length: 10 }, (_, i) => marker(`S${i}`, '종목', 50, 30 * i))
    expect(placeLabels(markers, 400, 8)).toHaveLength(8)
  })
})

describe('signalMapTitle', () => {
  it('가장 많은 상태를 문장으로 쓴다', () => {
    expect(signalMapTitle([group('상승추세 눌림목', 347), group('낙폭과대·위험', 1825)])).toBe(
      '2,172종목 중 1,825종목이 ‘낙폭과대·위험’ 상태입니다',
    )
  })

  it('동률이면 함께 적고, 종목이 없으면 null이다', () => {
    expect(signalMapTitle([group('상승추세 눌림목', 5), group('낙폭과대·위험', 5), group('추세 연장·과열', 1)])).toBe(
      '11종목 중 ‘상승추세 눌림목’, ‘낙폭과대·위험’ 상태가 5종목씩 가장 많습니다',
    )
    expect(signalMapTitle([group('상승추세 눌림목', 0)])).toBeNull()
  })
})

describe('formatCountChange', () => {
  it('부호 대신 말로 적고, 비교할 수 없으면 null이다', () => {
    expect(formatCountChange(1200)).toBe('1,200 늘었음')
    expect(formatCountChange(-83)).toBe('83 줄었음')
    expect(formatCountChange(0)).toBe('변화 없음')
    expect(formatCountChange(null)).toBeNull()
  })
})
