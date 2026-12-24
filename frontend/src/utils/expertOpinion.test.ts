import { describe, expect, it } from 'vitest'
import type { ExpertOpinion, Stance } from '../types/expertOpinion'
import { formatVideoTime, groupByStance, opinionTitle, videoUrlAt } from './expertOpinion'

function opinionsOf(...stances: Stance[]): ExpertOpinion[] {
  return stances.map((stance, index) => ({
    name: `전문가${index + 1}`,
    stance,
    stanceLabel: '',
    saidAt: '',
    headline: '',
    pointLabel: '',
    point: '',
    details: [],
    sources: [],
  }))
}

const titleOf = (...stances: Stance[]) => opinionTitle(groupByStance(opinionsOf(...stances)))

describe('groupByStance', () => {
  it('사람이 없는 성향도 빈 묶음으로 남긴다', () => {
    const groups = groupByStance(opinionsOf('NEUTRAL', 'OPTIMISTIC', 'NEUTRAL'))

    expect(groups.map((group) => [group.label, group.names])).toEqual([
      ['낙관', ['전문가2']],
      ['중립', ['전문가1', '전문가3']],
      ['비관', []],
    ])
  })
})

describe('opinionTitle', () => {
  it('가장 많은 성향을 제목으로 말한다', () => {
    expect(titleOf('NEUTRAL', 'NEUTRAL', 'NEUTRAL', 'NEUTRAL', 'OPTIMISTIC')).toBe('5명 중 4명이 중립입니다')
  })

  it('모두 같으면 모두라고 말한다', () => {
    expect(titleOf('PESSIMISTIC', 'PESSIMISTIC')).toBe('2명 모두 비관입니다')
  })

  it('가장 많은 쪽이 둘이면 한쪽을 고르지 않고 인원을 적는다', () => {
    expect(titleOf('OPTIMISTIC', 'OPTIMISTIC', 'NEUTRAL', 'PESSIMISTIC', 'PESSIMISTIC')).toBe(
      '낙관 2명, 중립 1명, 비관 2명입니다',
    )
  })

  it('한 명뿐이거나 아무도 없을 때도 말이 된다', () => {
    expect(titleOf('OPTIMISTIC')).toBe('전문가1의 의견은 낙관입니다')
    expect(titleOf()).toBe('전문가 의견')
  })
})

describe('영상 링크', () => {
  it('한 시간이 넘으면 시까지 적는다', () => {
    expect([0, 65, 180, 3662].map(formatVideoTime)).toEqual(['0:00', '1:05', '3:00', '1:01:02'])
  })

  it('말한 시각부터 재생하는 주소를 만든다', () => {
    expect(videoUrlAt('Hdnahz38Cio', 180)).toBe('https://www.youtube.com/watch?v=Hdnahz38Cio&t=180s')
  })
})
