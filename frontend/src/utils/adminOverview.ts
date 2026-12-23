import type {
  AdminCommunityStatus,
  AdminContentStatus,
  AdminScoreGroup,
  AdminScoreStatus,
  BatchExecution,
} from '../types/admin'
import { formatDuration, isRunning, jobLabel, restartableExecutionIds } from './batchExecution'

// 서버가 한 번에 주는 최대치. 매일 도는 배치가 있어 적게 받으면 가끔 돌리는 작업의 기록이 밀려난다
export const STATUS_EXECUTION_LIMIT = 50

// 영역 하나의 조회 결과. 못 불러온 영역을 정상이나 0건으로 보이지 않게 상태를 함께 넘긴다
export type Area<T> = { state: 'loading' } | { state: 'error' } | { state: 'ready'; data: T }

export interface OverviewInput {
  scores: Area<AdminScoreStatus>
  contents: Area<AdminContentStatus>
  community: Area<AdminCommunityStatus>
  executions: Area<BatchExecution[]>
}

export interface KoreaNow {
  date: string
  // 자정부터 지난 분
  minutes: number
  // 0=일요일
  weekday: number
}

export function koreaNow(now: Date): KoreaNow {
  const shifted = new Date(now.getTime() + 9 * 60 * 60 * 1000)
  return {
    date: shifted.toISOString().slice(0, 10),
    minutes: shifted.getUTCHours() * 60 + shifted.getUTCMinutes(),
    weekday: shifted.getUTCDay(),
  }
}

export function clockText(minutes: number): string {
  return `${String(Math.floor(minutes / 60)).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`
}

// "12월 23일 수요일 18:45"
export function koreaNowText({ date, minutes, weekday }: KoreaNow): string {
  const [, month, day] = date.split('-').map(Number)
  return `${month}월 ${day}일 ${'일월화수목금토'[weekday]}요일 ${clockText(minutes)}`
}

// ---- 오늘 하루 시간표 ----

// done: 끝난 근거를 확인함, unrecorded: 시각이 지났지만 끝났다는 근거가 없음, unknown: 상태를 불러오지 못함
export type DayEventState = 'done' | 'running' | 'failed' | 'planned' | 'unrecorded' | 'unknown'

export interface DayEvent {
  label: string
  at: number
  // 실행 기록이 있는 작업만 끝난 시각(분)이 있다
  to?: number
  state: DayEventState
}

export interface DayLane {
  title: string
  summary: string
  events: DayEvent[]
}

export const DAY_EVENT_STATE_LABELS: Record<DayEventState, string> = {
  done: '완료 확인',
  running: '실행 중',
  failed: '실패',
  planned: '예정',
  unrecorded: '지났지만 기록 없음',
  unknown: '확인 못 함',
}

// 서버 @Scheduled 시각과 같은 값. 서버 쪽을 바꾸면 여기도 바꿀 것
const REFRESH_AT = 15 * 60 + 36
const FLOW_AT = 18 * 60 + 30
const BACKTEST_AT = 16 * 60 + 30
const VIDEO_SLOTS = [12 * 60, 19 * 60]
const DIGEST_SLOTS = [8 * 60 + 30, 13 * 60 + 30, 20 * 60 + 5]
const SUBSCRIPTION_AT = 19 * 60 + 45
const OVERSEAS_RANKING_AT = 8 * 60 + 30
const DOMESTIC_RANKING_AT = 20 * 60 + 20

// 정해진 시각이 지나도 작업이 도는 동안에는 기록이 아직 없다. 이 시간까지는 "기록 없음"으로 보지 않는다(수급 갱신이 약 7분)
const GRACE_MINUTES = 15

const UNKNOWN_SUMMARY = { loading: '불러오는 중', error: '확인 못 함' }

function minutesOf(dateTime: string): number {
  return Number(dateTime.slice(11, 13)) * 60 + Number(dateTime.slice(14, 16))
}

function pendingState(at: number, now: KoreaNow, area: Area<unknown>): DayEventState {
  if (now.minutes < at + GRACE_MINUTES) return 'planned'
  return area.state === 'ready' ? 'unrecorded' : 'unknown'
}

// 마지막으로 끝난 시각 하나만 남는 작업들. 그 시각 바로 앞의 회차만 끝났다고 말할 수 있고, 더 앞 회차는 근거가 없다
function slotEvents(
  slots: { at: number; label: string }[],
  lastDoneAt: string | null,
  now: KoreaNow,
  area: Area<unknown>,
): DayEvent[] {
  const doneMinutes = lastDoneAt?.slice(0, 10) === now.date ? minutesOf(lastDoneAt) : null
  const doneSlot = doneMinutes === null ? undefined : slots.filter((slot) => slot.at <= doneMinutes).at(-1)
  return slots.map((slot) => ({
    ...slot,
    state: slot === doneSlot ? 'done' : pendingState(slot.at, now, area),
  }))
}

// 오늘 이 Job이 돈 기록. 이어서 실행한 것은 마지막 시도만 남긴다(서버가 최신순으로 준다)
function runEvents(
  jobName: string,
  label: string,
  area: Area<BatchExecution[]>,
  now: KoreaNow,
  withDuration: boolean,
): DayEvent[] {
  if (area.state !== 'ready') return []
  const seen = new Set<number>()
  const events: DayEvent[] = []
  for (const execution of area.data) {
    const startedAt = execution.startTime ?? execution.createTime
    if (execution.jobName !== jobName || startedAt?.slice(0, 10) !== now.date) continue
    if (seen.has(execution.jobInstanceId)) continue
    seen.add(execution.jobInstanceId)
    const at = minutesOf(startedAt)
    if (isRunning(execution.status)) {
      events.unshift({ label, at, to: Math.max(at, now.minutes), state: 'running' })
      continue
    }
    const duration = formatDuration(startedAt, execution.endTime)
    events.unshift({
      label: duration === '-' || !withDuration ? label : `${label} ${duration}`,
      at,
      to: execution.endTime?.slice(0, 10) === now.date ? minutesOf(execution.endTime) : undefined,
      state: execution.status === 'COMPLETED' ? 'done' : 'failed',
    })
  }
  return events
}

function jobEvents(
  jobName: string,
  label: string,
  scheduledAt: number | null,
  area: Area<BatchExecution[]>,
  now: KoreaNow,
  withDuration = true,
): DayEvent[] {
  const events = runEvents(jobName, label, area, now, withDuration)
  if (scheduledAt !== null && !events.some((event) => event.at >= scheduledAt)) {
    events.push({ label, at: scheduledAt, state: pendingState(scheduledAt, now, area) })
  }
  return events
}

function summaryOf<T>(area: Area<T>, text: (data: T) => string): string {
  return area.state === 'ready' ? text(area.data) : UNKNOWN_SUMMARY[area.state]
}

function shortDate(date: string | null): string {
  return date ? date.slice(5) : '없음'
}

function groupName({ group }: AdminScoreGroup): string {
  return group === 'DOMESTIC' ? '국내' : '해외'
}

function dataOf<T>(area: Area<T>): T | null {
  return area.state === 'ready' ? area.data : null
}

export function buildDayLanes(input: OverviewInput, now: KoreaNow): DayLane[] {
  const { scores, contents, community, executions } = input
  const isWeekday = now.weekday >= 1 && now.weekday <= 5
  const content = dataOf(contents)

  const lanes: DayLane[] = [
    {
      title: '가격·점수',
      summary: summaryOf(scores, ({ groups }) =>
        groups.map((group) => `${groupName(group)} ${shortDate(group.latestDate)}`).join(' · '),
      ),
      events: jobEvents('marketRefreshJob', '전종목 갱신', isWeekday ? REFRESH_AT : null, executions, now),
    },
    {
      title: '수급',
      summary: summaryOf(scores, ({ flowLatestTradeDate }) =>
        flowLatestTradeDate ? `${shortDate(flowLatestTradeDate)}까지 저장` : '저장된 수급 없음',
      ),
      // 수급 갱신 자체는 실행 기록이 없다. 갱신이 중단 없이 끝나야 이어서 도는 점수 계산을 근거로 쓴다.
      // 걸린 시간은 점수 계산 몫뿐이라 갱신 시간으로 읽히지 않게 적지 않는다
      events: jobEvents('flowScoreJob', '갱신과 점수', isWeekday ? FLOW_AT : null, executions, now, false),
    },
    {
      title: '영상',
      summary: summaryOf(contents, ({ video }) =>
        [
          `자막 대기 ${video.waitingTranscript}`,
          `요약 대기 ${video.waitingSummary}`,
          ...(video.failed > 0 ? [`실패 ${video.failed}`] : []),
        ].join(' · '),
      ),
      events: slotEvents(
        VIDEO_SLOTS.map((at) => ({ at, label: '수집' })),
        content?.video.lastCollectedAt ?? null,
        now,
        contents,
      ),
    },
    {
      title: '텔레그램',
      summary: summaryOf(contents, ({ telegram }) =>
        telegram.enabledChannels === 0
          ? '켜진 채널 없음'
          : `오늘 채널 ${telegram.enabledChannels}곳 중 ${telegram.digestedChannels}곳 생성`,
      ),
      events: slotEvents(
        DIGEST_SLOTS.map((at) => ({ at, label: '다이제스트' })),
        content?.telegram.lastDigestAt ?? null,
        now,
        contents,
      ),
    },
    {
      title: '알림·구독',
      summary: '받을 사람이 없으면 기록이 없어요',
      events: [
        ...slotEvents(
          isWeekday
            ? [
                { at: OVERSEAS_RANKING_AT, label: '해외 랭킹' },
                { at: DOMESTIC_RANKING_AT, label: '국내 랭킹' },
              ]
            : [],
          dataOf(community)?.lastRankingNotifiedAt ?? null,
          now,
          community,
        ),
        // 구독 갱신 결제는 서버가 실행 여부를 남기지 않아 끝났다고 확인할 방법이 없다
        {
          at: SUBSCRIPTION_AT,
          label: '구독 결제',
          state: now.minutes < SUBSCRIPTION_AT + GRACE_MINUTES ? ('planned' as const) : ('unrecorded' as const),
        },
      ].sort((a, b) => a.at - b.at),
    },
  ]

  const backtests = jobEvents(
    'backtestWeeklyJob',
    '주간 백테스트',
    now.weekday === 5 ? BACKTEST_AT : null,
    executions,
    now,
  )
  if (backtests.length > 0) {
    lanes.splice(2, 0, { title: '백테스트', summary: '매주 금요일', events: backtests })
  }
  return lanes
}

// ---- 확인할 일 ----

export interface OverviewIssue {
  id: string
  tone: 'bad' | 'warn'
  tag: string
  text: string
  detail: string
  action?: { label: string; to: string } | { label: string; restart: BatchExecution }
}

// 아직 손봐야 하는 배치 실패. 이어서 실행했거나, 그 뒤에 같은 작업이 끝까지 돌았으면 이미 해결된 것으로 본다
export function openFailures(executions: BatchExecution[]): BatchExecution[] {
  const restartable = restartableExecutionIds(executions)
  return executions.filter(
    (execution) =>
      execution.status === 'FAILED' &&
      restartable.has(execution.executionId) &&
      !executions.some(
        (other) =>
          other.jobName === execution.jobName &&
          other.status === 'COMPLETED' &&
          other.executionId > execution.executionId,
      ),
  )
}

// Grafana 알림 ScoreMarketCoverageLow와 같은 기준
const COVERAGE_LIMIT = 0.9

function scoreIssues({ groups }: AdminScoreStatus, refreshing: boolean): OverviewIssue[] {
  const action = { label: '작업 실행', to: '/admin/jobs?job=refresh' }
  const issues: OverviewIssue[] = []
  for (const group of groups) {
    const name = groupName(group)
    if (group.overdue) {
      issues.push({
        id: `overdue-${group.group}`,
        tone: 'bad',
        tag: '점수 지연',
        text: group.latestDate
          ? `${name} 점수가 ${shortDate(group.latestDate)}에 멈춰 있어요`
          : `${name} 점수가 하나도 없어요`,
        detail: `${shortDate(group.expectedDate)} 점수가 나와 있어야 해요`,
        action,
      })
    }
    // 갱신이 도는 중에는 먼저 끝난 종목이 최신 날짜를 당겨 잠시 낮게 보인다
    if (refreshing || !group.latestDate) continue
    const low = group.markets.filter(
      ({ scoredStocks, targetStocks }) => targetStocks > 0 && scoredStocks / targetStocks < COVERAGE_LIMIT,
    )
    if (low.length > 0) {
      issues.push({
        id: `coverage-${group.group}`,
        tone: 'warn',
        tag: '점수 누락',
        text: `${low.map(({ market }) => market).join(', ')} 종목 일부에 ${shortDate(group.latestDate)} 점수가 없어요`,
        detail: low
          .map((market) => `${market.market} ${coverageText(market.scoredStocks, market.targetStocks)}`)
          .join(' · '),
        action,
      })
    }
    if (group.normalizedStocks === 0) {
      issues.push({
        id: `normalized-${group.group}`,
        tone: 'warn',
        tag: '순위 누락',
        text: `${name} ${shortDate(group.latestDate)} 점수에 순위가 계산되지 않았어요`,
        detail: '점수는 있지만 랭킹 정렬에 쓰는 백분위가 비어 있어요',
        action,
      })
    }
  }
  return issues
}

function contentIssues({ video, gemini }: AdminContentStatus): OverviewIssue[] {
  const issues: OverviewIssue[] = []
  if (video.overdueTranscript > 0) {
    issues.push({
      id: 'transcript',
      tone: 'warn',
      tag: '자막 대기',
      text: `영상 ${video.overdueTranscript}건이 24시간 넘게 자막을 기다려요`,
      detail: '자막은 로컬에서 받아 올려야 채워져요',
      action: { label: '영상 보기', to: '/admin/video-feed' },
    })
  }
  if (gemini.budget > 0 && gemini.used >= gemini.budget) {
    issues.push({
      id: 'gemini',
      tone: 'warn',
      tag: '호출 한도',
      text: `오늘 Gemini 호출 ${gemini.budget}회를 모두 썼어요`,
      detail: '남은 요약과 다이제스트는 자정에 한도가 초기화된 뒤 처리할 수 있어요',
    })
  }
  return issues
}

function communityIssues({ hiddenPosts, hiddenComments, unresolvedRefunds }: AdminCommunityStatus): OverviewIssue[] {
  const issues: OverviewIssue[] = []
  if (unresolvedRefunds > 0) {
    issues.push({
      id: 'refund',
      tone: 'bad',
      tag: '환불 확인',
      text: `결과를 모르는 환불이 ${unresolvedRefunds}건 있어요`,
      detail: '토스에 요청했지만 성공했는지 확인되지 않았어요',
      action: { label: '결제·환불', to: '/admin/payments' },
    })
  }
  if (hiddenPosts + hiddenComments > 0) {
    issues.push({
      id: 'moderation',
      tone: 'warn',
      tag: '신고',
      text: `신고로 숨겨진 글과 댓글이 ${hiddenPosts + hiddenComments}건 있어요`,
      detail: `글 ${hiddenPosts} · 댓글 ${hiddenComments}`,
      action: { label: '신고 관리', to: '/admin/moderation' },
    })
  }
  return issues
}

export function buildIssues({ scores, contents, community, executions }: OverviewInput): OverviewIssue[] {
  const runs = dataOf(executions) ?? []
  const refreshing = runs.some((run) => run.jobName === 'marketRefreshJob' && isRunning(run.status))
  const failures = openFailures(runs).map((run): OverviewIssue => {
    const startedAt = run.startTime ?? run.createTime
    return {
      id: `batch-${run.executionId}`,
      tone: 'bad',
      tag: '배치 실패',
      text: `${jobLabel(run.jobName)} #${run.executionId}이 끝나지 못했어요`,
      detail: startedAt ? `${startedAt.slice(5, 10)} ${startedAt.slice(11, 16)} 시작` : '시작 시각 기록 없음',
      action: { label: '이어서 실행', restart: run },
    }
  })
  const issues = [
    ...failures,
    ...(scores.state === 'ready' ? scoreIssues(scores.data, refreshing) : []),
    ...(contents.state === 'ready' ? contentIssues(contents.data) : []),
    ...(community.state === 'ready' ? communityIssues(community.data) : []),
  ]
  return [...issues.filter(({ tone }) => tone === 'bad'), ...issues.filter(({ tone }) => tone === 'warn')]
}

const AREA_LABELS: Record<keyof OverviewInput, string> = {
  scores: '점수와 수급',
  contents: '영상과 텔레그램',
  community: '신고와 환불',
  executions: '배치 실행 기록',
}

export function failedAreas(input: OverviewInput): string[] {
  return (Object.keys(AREA_LABELS) as (keyof OverviewInput)[])
    .filter((key) => input[key].state === 'error')
    .map((key) => AREA_LABELS[key])
}

// 화면 제목으로 쓰는 한 문장. 확인하지 못한 것을 정상이라고 말하지 않는다
export function overviewHeadline(input: OverviewInput, issueCount: number): string {
  if (Object.values(input).some(({ state }) => state === 'loading')) return '오늘 상태를 확인하고 있어요'
  if (input.scores.state === 'error' && issueCount === 0) return '점수 상태를 확인하지 못했어요'
  const count =
    issueCount > 0
      ? `확인할 일이 ${issueCount}건 있어요`
      : failedAreas(input).length > 0
        ? '일부 상태는 확인하지 못했어요'
        : '확인할 일이 없어요'
  return `${scoreClause(input.scores)} ${count}`
}

function scoreClause(scores: Area<AdminScoreStatus>): string {
  if (scores.state !== 'ready') return '점수 상태를 확인하지 못했고,'
  const late = scores.data.groups.filter(({ overdue }) => overdue)
  if (late.length > 0) return `${late.map(groupName).join('·')} 점수가 늦어지고 있고,`
  const known = scores.data.groups.filter(({ expectedDate }) => expectedDate !== null)
  if (known.length === 0) return '점수가 제때 나왔는지 알 수 없고,'
  const prefix = known.length === scores.data.groups.length ? '' : `${known.map(groupName).join('·')} `
  return `${prefix}점수는 제때 나왔고,`
}

// 버림으로 자른다 - 반올림하면 한 종목이 빠져도 100%로 보인다
export function coverageText(scored: number, target: number): string {
  return `${Math.floor((scored / target) * 1000) / 10}%`
}

// ---- 메뉴 옆 건수 ----

export function menuBadges(data: {
  executions?: BatchExecution[]
  contents?: AdminContentStatus
  community?: AdminCommunityStatus
}): Record<string, number> {
  const { executions, contents, community } = data
  return {
    '/admin/batch': executions ? openFailures(executions).length : 0,
    '/admin/video-feed': contents?.video.overdueTranscript ?? 0,
    '/admin/moderation': community ? community.hiddenPosts + community.hiddenComments : 0,
    '/admin/payments': community?.unresolvedRefunds ?? 0,
  }
}
