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
  const size = { width: 400, height: 340 }
  const sides = (markers: PlacedPoint[], limit = 8) =>
    placeLabels(markers, size, limit).map(({ code, side }) => [code, side])

  it('오른쪽에 자리가 없으면 왼쪽에 붙인다', () => {
    expect(sides([marker('A', '삼성전자', 100, 50), marker('B', '현대차', 390, 150)])).toEqual([
      ['A', 'right'],
      ['B', 'left'],
    ])
  })

  it('나란히 붙은 관심종목은 서로 반대쪽에 이름을 붙인다', () => {
    expect(sides([marker('A', '삼성전자', 100, 100), marker('B', '셀트리온', 108, 100)])).toEqual([
      ['A', 'left'],
      ['B', 'right'],
    ])
  })

  it('양옆이 막히면 위, 위도 막히면 아래에 붙인다', () => {
    const middle = marker('B', '셀트리온', 100, 100)
    const beside = [marker('L', '가', 70, 100), marker('R', '나', 130, 100)]
    const above = [marker('TL', '다', 70, 78), marker('TR', '라', 130, 78)]
    expect(sides([middle, ...beside])[0]).toEqual(['B', 'topRight'])
    expect(sides([middle, ...beside, ...above])[0]).toEqual(['B', 'bottomRight'])
  })

  it('가운데 선에 걸치지 않는 자리를 먼저 쓰고, 없으면 걸쳐서라도 붙인다', () => {
    expect(sides([marker('A', '삼성전자', 210, 167)])).toEqual([['A', 'topRight']])
    expect(sides([marker('A', '삼성전자', 200, 170)])).toEqual([['A', 'right']])
  })

  it('앞 종목의 이름이 뒤 종목의 하나뿐인 자리를 막으면 앞 이름을 옮긴다', () => {
    // 운영 화면에서 이름이 빠졌던 관심종목 배치(2026-12-22, 지도 폭 666px).
    const labels = placeLabels(
      [
        marker('475150', 'SK이터닉스', 348, 167),
        marker('005930', '삼성전자', 308, 154),
        marker('000660', 'SK하이닉스', 226, 160),
        marker('007660', '이수페타시스', 232, 160),
        marker('034020', '두산에너빌리티', 464, 225),
        marker('295310', '에이치브이엠', 596, 282),
      ],
      { width: 666, height: 340 },
      8,
    )
    expect(labels).toHaveLength(6)
  })

  it('귀퉁이의 구역 이름 자리에는 붙이지 않는다', () => {
    const beside = [marker('L', '가', 70, 40), marker('R', '나', 130, 40)]
    expect(sides([marker('B', '셀트리온', 100, 40), ...beside])[0]).toEqual(['B', 'bottomRight'])
  })

  it('붙일 자리가 모두 막히면 이름을 생략한다', () => {
    const around = [78, 100, 122].flatMap((y) => [marker(`L${y}`, '가', 70, y), marker(`R${y}`, '나', 130, y)])
    expect(sides([marker('B', '셀트리온', 100, 100), ...around]).map(([code]) => code)).not.toContain('B')
  })

  it('정해진 개수까지만 붙인다', () => {
    const markers = Array.from({ length: 10 }, (_, i) => marker(`S${i}`, '종목', 50, 40 + 25 * i))
    expect(sides(markers)).toHaveLength(8)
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
