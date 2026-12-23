import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ScorePointResponse } from '../types/score'
import { describeStateDuration, recentTrail, scoreLinePath, stateChangeTitle, stateRuns } from './scoreHistory'

const HOT = '추세 연장·과열'
const DROP = '낙폭과대·위험'

// 12월 1일부터 하루씩 - 마지막 점의 날짜가 quadrants.length일이 된다.
function pointsOf(quadrants: (string | null)[]): ScorePointResponse[] {
  return quadrants.map((quadrant, index) => ({
    scoreDate: `2026-12-${String(index + 1).padStart(2, '0')}`,
    trendScore: 60,
    meanReversionScore: 40,
    quadrant,
  }))
}

describe('describeStateDuration', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(2026, 11, 5, 9))
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('바뀐 날부터 며칠째인지와 이전 상태를 말한다', () => {
    expect(describeStateDuration(pointsOf([DROP, DROP, HOT, HOT, HOT]))).toBe(
      '12월 3일 낙폭과대·위험에서 바뀌어 3거래일째입니다.',
    )
  })

  it('마지막 날 바뀌었으면 1거래일째다', () => {
    expect(describeStateDuration(pointsOf([HOT, HOT, HOT, HOT, DROP]))).toBe(
      '12월 5일 추세 연장·과열에서 바뀌어 1거래일째입니다.',
    )
  })

  it('바뀌기 전 상태를 모르면 언제부터인지만 말한다', () => {
    expect(describeStateDuration(pointsOf([DROP, null, null, HOT, HOT]))).toBe('12월 4일부터 2거래일째입니다.')
  })

  it('이력이 짧고 내내 같으면 말하지 않는다', () => {
    expect(describeStateDuration(pointsOf([HOT, HOT, HOT, HOT, HOT]))).toBeNull()
  })

  it('60개가 모두 같으면 그만큼 이어졌다고 말한다', () => {
    const points = Array.from({ length: 60 }, () => ({ ...pointsOf([HOT])[0], scoreDate: '2026-12-04' }))
    expect(describeStateDuration(points)).toBe('60거래일 넘게 같은 상태입니다.')
  })

  it('이력이 없거나 최신 상태가 없으면 말하지 않는다', () => {
    expect(describeStateDuration([])).toBeNull()
    expect(describeStateDuration(pointsOf([HOT, HOT, HOT, HOT, null]))).toBeNull()
  })

  it('최신 산출일이 4일보다 오래되면 말하지 않는다', () => {
    const points = pointsOf([DROP, DROP, HOT, HOT, HOT])
    vi.setSystemTime(new Date(2026, 11, 9, 9))
    expect(describeStateDuration(points)).not.toBeNull()
    vi.setSystemTime(new Date(2026, 11, 10, 9))
    expect(describeStateDuration(points)).toBeNull()
  })
})

describe('stateRuns', () => {
  it('같은 상태가 이어진 날을 한 구간으로 묶고, 모르는 날은 따로 둔다', () => {
    expect(stateRuns(pointsOf([HOT, HOT, null, DROP]))).toEqual([
      { quadrant: HOT, start: 0, length: 2 },
      { quadrant: null, start: 2, length: 1 },
      { quadrant: DROP, start: 3, length: 1 },
    ])
  })
})

describe('stateChangeTitle', () => {
  it('상태가 바뀐 횟수를 말한다', () => {
    expect(stateChangeTitle(pointsOf([HOT, DROP, DROP, HOT]))).toBe('4거래일 동안 상태가 2번 바뀌었습니다')
    expect(stateChangeTitle(pointsOf([HOT, HOT]))).toBe('2거래일 동안 상태가 바뀌지 않았습니다')
  })

  it('모르는 날을 사이에 두고 같은 상태면 바뀐 것으로 세지 않는다', () => {
    expect(stateChangeTitle(pointsOf([HOT, null, HOT, null, DROP]))).toBe('5거래일 동안 상태가 1번 바뀌었습니다')
  })
})

describe('scoreLinePath', () => {
  it('높은 점수일수록 위(작은 y)에 그린다', () => {
    expect(scoreLinePath([0, 50, 100])).toBe('M16.67 100.00L50.00 50.00L83.33 0.00')
  })

  it('값이 없는 날에서 선을 끊는다', () => {
    expect(scoreLinePath([10, null, 30])).toBe('M16.67 90.00M83.33 70.00')
  })

  it('값이 하나거나 없어도 깨지지 않는다', () => {
    expect(scoreLinePath([40])).toBe('M50.00 60.00')
    expect(scoreLinePath([])).toBe('')
  })
})

describe('recentTrail', () => {
  it('최근 20개에서 두 점수가 모두 있는 날만 남긴다', () => {
    const points = pointsOf(Array.from({ length: 25 }, () => HOT))
    points[10].trendScore = null
    const trail = recentTrail(points)
    expect(trail).toHaveLength(19)
    expect(trail[0].scoreDate).toBe('2026-12-06')
  })

  it('최신일 점수가 비면 지금 위치를 말할 수 없어 비운다', () => {
    const points = pointsOf([HOT, HOT, HOT])
    points[2].meanReversionScore = null
    expect(recentTrail(points)).toEqual([])
    expect(recentTrail([])).toEqual([])
  })
})
