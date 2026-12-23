import type { BatchExecution } from '../types/admin'
import { isRunning, statusLabel } from './batchExecution'
import { shiftDateString } from './dateFilter'

export type AdminJobTab = 'data' | 'content' | 'backtest'
export type AdminTone = 'ok' | 'warn' | 'bad' | 'run' | 'none'

export interface AdminJob {
  id: string
  tab: AdminJobTab
  group: string
  name: string
  summary: string
  // 알려진 소요 시간. 재 본 적이 없으면 비워 두고 화면에는 "-"로 보인다
  duration?: string
  // Spring Batch로 도는 작업만 있다. 없으면 서버에 실행 기록이 남지 않는다
  jobName?: string
}

export const ADMIN_JOB_TABS: { value: AdminJobTab; label: string }[] = [
  { value: 'data', label: '데이터' },
  { value: 'content', label: '콘텐츠' },
  { value: 'backtest', label: '백테스트' },
]

export const ADMIN_JOBS = [
  {
    id: 'stock-domestic',
    tab: 'data',
    group: '종목·가격',
    name: '국내 종목 목록 맞추기',
    summary: '신규 상장과 폐지 반영',
  },
  { id: 'stock-overseas', tab: 'data', group: '종목·가격', name: '해외 종목 목록 맞추기', summary: 'NASDAQ, NYSE' },
  {
    id: 'price-resettle',
    tab: 'data',
    group: '종목·가격',
    name: '가격 재확정',
    summary: '기간 안의 가격을 다시 받아 덮어쓰기',
    duration: '25분 이상',
    jobName: 'priceResettleJob',
  },
  {
    id: 'price-repair',
    tab: 'data',
    group: '종목·가격',
    name: '수정주가 점검·복구',
    summary: '분할과 병합으로 튄 종가 찾기',
  },
  {
    id: 'regular-close',
    tab: 'data',
    group: '종목·가격',
    name: '정규장 종가 확정',
    summary: '1분봉으로 마감가 다시 확정',
    duration: '약 1시간 30분',
    jobName: 'regularCloseBackfillJob',
  },
  {
    id: 'refresh',
    tab: 'data',
    group: '점수',
    name: '가격과 점수 채우기',
    summary: '비어 있는 날짜를 오늘까지',
    duration: '1시간 이상',
    jobName: 'marketRefreshJob',
  },
  {
    id: 'score-rebuild',
    tab: 'data',
    group: '점수',
    name: '점수 재구성',
    summary: '선택한 날짜부터 새로 계산',
    jobName: 'scoreRebuildJob',
  },
  {
    id: 'trading-refresh',
    tab: 'data',
    group: '수급',
    name: '수급 이력 갱신',
    summary: '최근 20거래일',
    duration: '약 7분',
  },
  {
    id: 'trading-backfill',
    tab: 'data',
    group: '수급',
    name: '수급 이력 백필',
    summary: '과거 거래일 채우기',
    duration: '약 26분',
  },
  {
    id: 'flow-score',
    tab: 'data',
    group: '수급',
    name: '수급 점수 백필',
    summary: '기간을 정해 다시 계산',
    jobName: 'flowScoreJob',
  },
  { id: 'video-collect', tab: 'content', group: '영상', name: '전체 채널 영상 수집', summary: '새 영상을 지금 모으기' },
  {
    id: 'video-transcribe',
    tab: 'content',
    group: '영상',
    name: '자막 수집 다시 요청',
    summary: '자막 대기 영상에 이벤트 재발행',
  },
  {
    id: 'video-summarize',
    tab: 'content',
    group: '영상',
    name: 'AI 요약 다시 요청',
    summary: '요약 대기 영상에 이벤트 재발행',
  },
  { id: 'video-cleanup', tab: 'content', group: '영상', name: '지난 영상 정리', summary: '14일이 지난 영상 영구 삭제' },
  {
    id: 'telegram-collect',
    tab: 'content',
    group: '텔레그램',
    name: '전체 채널 글 수집',
    summary: '새 글을 지금 모으기',
  },
  {
    id: 'telegram-digest',
    tab: 'content',
    group: '텔레그램',
    name: 'AI 다이제스트 다시 요청',
    summary: '오늘자 생성 이벤트 재발행',
  },
  {
    id: 'telegram-cleanup',
    tab: 'content',
    group: '텔레그램',
    name: '지난 텔레그램 글 정리',
    summary: '14일이 지난 글 영구 삭제',
  },
  {
    id: 'backtest-dataset',
    tab: 'backtest',
    group: '준비',
    name: '백테스트 데이터 준비',
    summary: '상위 500개 종목과 벤치마크 지수',
    jobName: 'backtestDatasetJob',
  },
  { id: 'backtest-stock', tab: 'backtest', group: '실행', name: '종목 백테스트', summary: '종목 하나만 실행' },
  {
    id: 'backtest-universe',
    tab: 'backtest',
    group: '실행',
    name: '유니버스 백테스트',
    summary: '국내와 해외 상위 500개 전체',
    duration: '수십 분 이상',
    jobName: 'backtestUniverseJob',
  },
  {
    id: 'backtest-cross',
    tab: 'backtest',
    group: '실행',
    name: '횡단면 백테스트',
    summary: '같은 날짜의 종목을 줄 세워 비교',
    jobName: 'crossSectionalBacktestJob',
  },
] as const satisfies readonly AdminJob[]

export type AdminJobId = (typeof ADMIN_JOBS)[number]['id']

// 서버의 BatchJobGroups와 같은 묶음. 묶음 안에서 하나라도 돌고 있으면 서버가 409로 거절한다 - 서버 쪽을 바꾸면 여기도 바꿀 것
const EXCLUSIVE_GROUPS = [
  ['scoreRebuildJob', 'marketRefreshJob', 'priceResettleJob', 'regularCloseBackfillJob'],
  ['backtestWeeklyJob', 'backtestDatasetJob', 'backtestUniverseJob', 'crossSectionalBacktestJob'],
]

// 지금 돌고 있어서 이 Job을 시작할 수 없게 막는 실행. 없으면 null
export function findConflict(jobName: string, executions: BatchExecution[]): BatchExecution | null {
  const group = EXCLUSIVE_GROUPS.find((names) => names.includes(jobName)) ?? [jobName]
  return executions.find((execution) => isRunning(execution.status) && group.includes(execution.jobName)) ?? null
}

// 이 Job의 최근 실행(서버가 최신순으로 준다)
export function recentRuns(jobName: string, executions: BatchExecution[], count: number): BatchExecution[] {
  return executions.filter((execution) => execution.jobName === jobName).slice(0, count)
}

export function runTone(status: string): AdminTone {
  if (isRunning(status)) return 'run'
  if (status === 'COMPLETED') return 'ok'
  if (status === 'FAILED') return 'bad'
  return 'warn'
}

// 서버 시각이 한국 시간 문자열이라 비교할 오늘도 한국 날짜로 구한다(브라우저 시간대와 무관)
export function todayInKorea(now: Date = new Date()): string {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(now)
}

// "오늘 15:36 완료", "어제 실패", "12-10 완료". 실행 중이면 시각 없이 "실행 중"
export function lastRunText(execution: BatchExecution, today: string): string {
  const label = statusLabel(execution.status)
  const startedAt = execution.startTime ?? execution.createTime
  if (isRunning(execution.status) || !startedAt) return label
  const date = startedAt.slice(0, 10)
  if (date === today) return `오늘 ${startedAt.slice(11, 16)} ${label}`
  if (date === shiftDateString(today, -1)) return `어제 ${label}`
  return `${date.slice(5)} ${label}`
}
