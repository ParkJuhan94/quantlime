import { describe, expect, it } from 'vitest'
import {
  QUADRANT_BADGE_STYLES,
  QUADRANT_CODES,
  QUADRANT_COLOR_VARS,
  QUADRANT_DOT_STYLES,
  QUADRANT_LINE_COLORS,
  QUADRANT_ORDER,
  quadrantFromCode,
  quadrantOf,
} from './quadrantStyle'

// 백엔드가 내려주는 사분면 한글 라벨과 이 매핑 키가 어긋나면 화면에서 색이 조용히 빠진다 -
// 세 상수가 같은 4개 라벨을 빠짐없이 공유하는지 고정한다
describe('quadrantStyle', () => {
  it('표시 순서는 4개이고 중복이 없다', () => {
    expect(QUADRANT_ORDER).toHaveLength(4)
    expect(new Set(QUADRANT_ORDER).size).toBe(4)
  })

  it('모든 라벨이 선 색상과 배지 스타일 양쪽에 정의돼 있다', () => {
    for (const label of QUADRANT_ORDER) {
      expect(QUADRANT_LINE_COLORS[label], `${label} 선 색상`).toBe(`var(${QUADRANT_COLOR_VARS[label]})`)
      expect(QUADRANT_BADGE_STYLES[label], `${label} 배지 스타일`).toBeTruthy()
    }
  })

  it('두 매핑에는 표시 순서에 없는 라벨이 섞여 있지 않다', () => {
    expect(Object.keys(QUADRANT_LINE_COLORS).sort()).toEqual([...QUADRANT_ORDER].sort())
    expect(Object.keys(QUADRANT_BADGE_STYLES).sort()).toEqual([...QUADRANT_ORDER].sort())
    expect(Object.keys(QUADRANT_DOT_STYLES).sort()).toEqual([...QUADRANT_ORDER].sort())
  })

  it('canvas용 색 변수는 점 스타일과 같은 색이다', () => {
    for (const label of QUADRANT_ORDER) {
      expect(QUADRANT_COLOR_VARS[label]).toBe(QUADRANT_DOT_STYLES[label].replace('bg-', '--color-'))
    }
  })

  it('두 점수가 각각 50을 넘는지로 사분면을 가른다(50은 넘지 않은 것으로 본다)', () => {
    expect(quadrantOf(60, 60)).toBe('상승추세 눌림목')
    expect(quadrantOf(60, 50)).toBe('추세 연장·과열')
    expect(quadrantOf(50, 60)).toBe('낙폭과대·위험')
    expect(quadrantOf(50, 50)).toBe('하락추세 반등실패')
  })

  it('점수가 하나라도 없으면 사분면이 없다', () => {
    expect(quadrantOf(null, 60)).toBeNull()
    expect(quadrantOf(60, null)).toBeNull()
  })
})

describe('quadrantFromCode', () => {
  it('주소에 담는 코드를 상태 이름으로 되돌린다', () => {
    for (const label of QUADRANT_ORDER) {
      expect(quadrantFromCode(QUADRANT_CODES[label])).toBe(label)
    }
  })

  it('값이 없거나 모르는 코드면 고르지 않은 것으로 본다', () => {
    expect(quadrantFromCode(null)).toBeNull()
    expect(quadrantFromCode('up')).toBeNull()
  })
})
