import { describe, expect, it } from 'vitest'
import type {
  AdminCommunityStatus,
  AdminContentStatus,
  AdminScoreGroup,
  AdminScoreStatus,
  BatchExecution,
} from '../types/admin'
import {
  buildDayLanes,
  buildIssues,
  coverageText,
  failedAreas,
  koreaNow,
  koreaNowText,
  menuBadges,
  openFailures,
  overviewHeadline,
  type Area,
  type OverviewInput,
} from './adminOverview'

const TODAY = '2026-12-23'

function ready<T>(data: T): Area<T> {
  return { state: 'ready', data }
}

function group(overrides: Partial<AdminScoreGroup> = {}): AdminScoreGroup {
  return {
    group: 'DOMESTIC',
    latestDate: TODAY,
    expectedDate: TODAY,
    overdue: false,
    normalizedStocks: 2600,
    markets: [{ market: 'KOSPI', scoredStocks: 940, targetStocks: 942 }],
    ...overrides,
  }
}

const SCORES: AdminScoreStatus = {
  groups: [
    group(),
    group({
      group: 'OVERSEAS',
      latestDate: '2026-12-22',
      expectedDate: '2026-12-22',
      markets: [{ market: 'NASDAQ', scoredStocks: 98, targetStocks: 100 }],
    }),
  ],
  flowLatestTradeDate: TODAY,
}

const CONTENTS: AdminContentStatus = {
  video: {
    waitingTranscript: 3,
    overdueTranscript: 0,
    waitingSummary: 2,
    failed: 0,
    lastCollectedAt: `${TODAY}T12:00:41`,
  },
  telegram: {
    enabledChannels: 5,
    digestedChannels: 4,
    lastDigestAt: `${TODAY}T13:31:02`,
    lastCollectedAt: `${TODAY}T18:00:03`,
  },
  gemini: { used: 14, budget: 18 },
}

const COMMUNITY: AdminCommunityStatus = {
  hiddenPosts: 0,
  hiddenComments: 0,
  unresolvedRefunds: 0,
  lastRankingNotifiedAt: `${TODAY}T08:30:01`,
}

function run(overrides: Partial<BatchExecution> = {}): BatchExecution {
  return {
    executionId: 10,
    jobInstanceId: overrides.executionId ?? 10,
    jobName: 'marketRefreshJob',
    status: 'COMPLETED',
    exitCode: 'COMPLETED',
    exitDescription: null,
    createTime: `${TODAY}T15:36:00`,
    startTime: `${TODAY}T15:36:00`,
    endTime: `${TODAY}T16:41:00`,
    steps: [],
    ...overrides,
  }
}

function input(overrides: Partial<OverviewInput> = {}): OverviewInput {
  return {
    scores: ready(SCORES),
    contents: ready(CONTENTS),
    community: ready(COMMUNITY),
    executions: ready([]),
    ...overrides,
  }
}

const NOW = koreaNow(new Date('2026-12-23T09:50:00Z')) // 수요일 18:50

function lane(title: string, source = input(), now = NOW) {
  const found = buildDayLanes(source, now).find((item) => item.title === title)
  if (!found) throw new Error(`${title} 줄이 없다`)
  return found
}

function states(title: string, source = input(), now = NOW) {
  return lane(title, source, now).events.map(({ at, state }) => [at, state])
}

describe('koreaNow', () => {
  it('브라우저 시간대와 무관하게 한국 날짜와 요일을 준다', () => {
    const now = koreaNow(new Date('2026-12-23T15:05:00Z'))
    expect(now).toEqual({ date: '2026-12-24', minutes: 5, weekday: 4 })
    expect(koreaNowText(now)).toBe('12월 24일 목요일 00:05')
  })
})

describe('buildDayLanes', () => {
  it('실행 기록이 있는 갱신은 걸린 시간과 함께 완료로 보인다', () => {
    expect(lane('가격·점수', input({ executions: ready([run()]) }))).toEqual({
      title: '가격·점수',
      summary: '국내 12-23 · 해외 12-22',
      events: [{ label: '전종목 갱신 1시간 5분', at: 936, to: 1001, state: 'done' }],
    })
  })

  it('수급은 점수 계산 기록으로 완료를 확인하되 걸린 시간은 적지 않는다', () => {
    const flow = run({ jobName: 'flowScoreJob', startTime: `${TODAY}T18:38:00`, endTime: `${TODAY}T18:40:00` })
    expect(lane('수급', input({ executions: ready([flow]) })).events).toEqual([
      { label: '갱신과 점수', at: 1118, to: 1120, state: 'done' },
    ])
  })

  it('정해진 시각 전에 돈 기동 캐치업은 오늘 정기 갱신을 대신하지 않는다', () => {
    const catchUp = run({ startTime: `${TODAY}T07:42:00`, endTime: `${TODAY}T08:10:00` })
    expect(states('가격·점수', input({ executions: ready([catchUp]) }))).toEqual([
      [462, 'done'],
      [936, 'unrecorded'],
    ])
  })

  it('이어서 실행한 갱신은 마지막 시도만 보인다', () => {
    const failed = run({ executionId: 10, jobInstanceId: 7, status: 'FAILED' })
    const resumed = run({ executionId: 11, jobInstanceId: 7, status: 'STARTED', startTime: `${TODAY}T18:40:00` })
    expect(lane('가격·점수', input({ executions: ready([{ ...resumed, endTime: null }, failed]) })).events).toEqual([
      { label: '전종목 갱신', at: 1120, to: 1130, state: 'running' },
    ])
  })

  it('마지막 시각만 남는 작업은 그 직전 회차만 완료로 보고 더 앞 회차는 기록 없음으로 둔다', () => {
    expect(states('텔레그램')).toEqual([
      [510, 'unrecorded'],
      [810, 'done'],
      [1205, 'planned'],
    ])
  })

  it('어제 끝난 기록은 오늘 회차의 근거가 되지 않는다', () => {
    const contents = ready({ ...CONTENTS, video: { ...CONTENTS.video, lastCollectedAt: '2026-12-22T19:00:41' } })
    expect(states('영상', input({ contents }))).toEqual([
      [720, 'unrecorded'],
      [1140, 'planned'],
    ])
  })

  it('작업이 도는 동안(15분)은 기록 없음으로 보지 않는다', () => {
    expect(states('수급', input(), { ...NOW, minutes: 1120 })).toEqual([[1110, 'planned']])
    expect(states('수급', input(), { ...NOW, minutes: 1125 })).toEqual([[1110, 'unrecorded']])
  })

  it('불러오지 못한 영역은 확인 못 함으로만 보이고 다른 영역은 그대로다', () => {
    const source = input({ contents: { state: 'error' } })
    expect(lane('영상', source).summary).toBe('확인 못 함')
    expect(states('영상', source)).toEqual([
      [720, 'unknown'],
      [1140, 'planned'],
    ])
    expect(states('알림·구독', source)[0]).toEqual([510, 'done'])
  })

  it('주말에는 평일 작업이 없고, 금요일에만 주간 백테스트 줄이 생긴다', () => {
    const saturday = { date: '2026-12-26', minutes: 1130, weekday: 6 }
    expect(lane('가격·점수', input(), saturday).events).toEqual([])
    expect(lane('알림·구독', input(), saturday).events.map(({ label }) => label)).toEqual(['구독 결제'])
    const friday = { date: '2026-12-25', minutes: 600, weekday: 5 }
    expect(states('백테스트', input(), friday)).toEqual([[990, 'planned']])
    expect(buildDayLanes(input(), NOW).some(({ title }) => title === '백테스트')).toBe(false)
  })
})

describe('openFailures', () => {
  it('이어서 실행했거나 뒤에 같은 작업이 끝까지 돈 실패는 뺀다', () => {
    const open = run({ executionId: 30, jobName: 'scoreRebuildJob', status: 'FAILED' })
    const resumed = [
      run({ executionId: 21, jobInstanceId: 20, jobName: 'priceResettleJob', status: 'STARTED' }),
      run({ executionId: 20, jobInstanceId: 20, jobName: 'priceResettleJob', status: 'FAILED' }),
    ]
    const superseded = [run({ executionId: 12 }), run({ executionId: 11, status: 'FAILED' })]
    expect(openFailures([open, ...resumed, ...superseded])).toEqual([open])
  })
})

describe('buildIssues', () => {
  it('모두 정상이면 비어 있다', () => {
    expect(buildIssues(input())).toEqual([])
  })

  it('위험한 것부터 보이고 배치 실패에는 이어서 실행을 붙인다', () => {
    const failure = run({ executionId: 128, jobName: 'regularCloseBackfillJob', status: 'FAILED' })
    const issues = buildIssues(
      input({
        executions: ready([failure]),
        contents: ready({ ...CONTENTS, video: { ...CONTENTS.video, overdueTranscript: 2 } }),
        community: ready({ ...COMMUNITY, hiddenPosts: 1, hiddenComments: 2, unresolvedRefunds: 1 }),
      }),
    )
    expect(issues.map(({ id, tone }) => [id, tone])).toEqual([
      ['batch-128', 'bad'],
      ['refund', 'bad'],
      ['transcript', 'warn'],
      ['moderation', 'warn'],
    ])
    expect(issues[0].action).toEqual({ label: '이어서 실행', restart: failure })
    expect(issues[3].detail).toBe('글 1 · 댓글 2')
  })

  it('점수 지연과 누락, 순위 누락을 알린다', () => {
    const late = group({
      latestDate: '2026-12-22',
      overdue: true,
      normalizedStocks: 0,
      markets: [
        { market: 'KOSPI', scoredStocks: 80, targetStocks: 100 },
        { market: 'KONEX', scoredStocks: 0, targetStocks: 0 },
      ],
    })
    const scores = ready({ ...SCORES, groups: [late] })
    expect(buildIssues(input({ scores })).map(({ id }) => id)).toEqual([
      'overdue-DOMESTIC',
      'coverage-DOMESTIC',
      'normalized-DOMESTIC',
    ])
    // 갱신이 도는 중의 낮은 비율은 일시적이라 알리지 않는다
    const running = run({ status: 'STARTED', endTime: null })
    expect(buildIssues(input({ scores, executions: ready([running]) })).map(({ id }) => id)).toEqual([
      'overdue-DOMESTIC',
    ])
  })

  it('Gemini 한도를 다 쓰면 알린다', () => {
    const contents = ready({ ...CONTENTS, gemini: { used: 18, budget: 18 } })
    expect(buildIssues(input({ contents })).map(({ id }) => id)).toEqual(['gemini'])
  })
})

describe('overviewHeadline', () => {
  it('점수와 확인할 일을 한 문장으로 말한다', () => {
    expect(overviewHeadline(input(), 0)).toBe('점수는 제때 나왔고, 확인할 일이 없어요')
    expect(overviewHeadline(input(), 3)).toBe('점수는 제때 나왔고, 확인할 일이 3건 있어요')
  })

  it('확인하지 못한 것을 정상이라고 말하지 않는다', () => {
    expect(overviewHeadline(input({ scores: { state: 'loading' } }), 0)).toBe('오늘 상태를 확인하고 있어요')
    const failed = input({ scores: { state: 'error' } })
    expect(overviewHeadline(failed, 0)).toBe('점수 상태를 확인하지 못했어요')
    expect(failedAreas(failed)).toEqual(['점수와 수급'])
    // 해외 장 달력을 못 받으면 국내만 말한다
    const unknownOverseas = ready({ ...SCORES, groups: [group(), group({ group: 'OVERSEAS', expectedDate: null })] })
    expect(overviewHeadline(input({ scores: unknownOverseas }), 0)).toBe('국내 점수는 제때 나왔고, 확인할 일이 없어요')
  })

  it('늦은 쪽을 말한다', () => {
    const scores = ready({ ...SCORES, groups: [group({ overdue: true }), group({ group: 'OVERSEAS' })] })
    expect(overviewHeadline(input({ scores }), 1)).toBe('국내 점수가 늦어지고 있고, 확인할 일이 1건 있어요')
  })
})

describe('coverageText', () => {
  it('한 종목이라도 빠지면 100%로 보이지 않는다', () => {
    expect(coverageText(9999, 10000)).toBe('99.9%')
    expect(coverageText(10, 10)).toBe('100%')
  })
})

describe('menuBadges', () => {
  it('메뉴별 건수를 주고 불러오지 못한 영역은 0으로 둔다', () => {
    expect(
      menuBadges({ community: { ...COMMUNITY, hiddenPosts: 1, hiddenComments: 2, unresolvedRefunds: 1 } }),
    ).toEqual({
      '/admin/batch': 0,
      '/admin/video-feed': 0,
      '/admin/moderation': 3,
      '/admin/payments': 1,
    })
  })
})
