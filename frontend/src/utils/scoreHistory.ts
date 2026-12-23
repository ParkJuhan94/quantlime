import type { ScorePointResponse } from '../types/score'
import { daysAgo } from './dateFilter'
import { formatScoreDate } from './scoreFormat'

export const SCORE_HISTORY_DAYS = 60
export const TRAIL_DAYS = 20

// 최신 산출일이 이보다 오래된 종목(거래정지 등)은 "며칠째"를 말하지 않는다 - 백엔드
// ScoreService.STATE_CHANGE_MAX_STALENESS_DAYS와 같은 값으로 유지할 것.
const MAX_STALENESS_DAYS = 4

/** 현재 상태가 며칠째이고 어디서 바뀌었는지 한 문장으로 만든다. 말할 수 있는 것이 없으면 null. */
export function describeStateDuration(points: ScorePointResponse[]): string | null {
  const latest = points.at(-1)
  if (!latest?.quadrant || daysAgo(latest.scoreDate) > MAX_STALENESS_DAYS) return null

  const previousIndex = points.findLastIndex((point) => point.quadrant !== latest.quadrant)
  if (previousIndex === -1) {
    return points.length >= SCORE_HISTORY_DAYS ? `${SCORE_HISTORY_DAYS}거래일 넘게 같은 상태입니다.` : null
  }

  const days = points.length - 1 - previousIndex
  const since = formatScoreDate(points[previousIndex + 1].scoreDate)
  const previous = points[previousIndex].quadrant
  return previous ? `${since} ${previous}에서 바뀌어 ${days}거래일째입니다.` : `${since}부터 ${days}거래일째입니다.`
}

export interface StateRun {
  quadrant: string | null
  start: number
  length: number
}

/** 같은 상태가 이어진 구간들. 상태를 모르는 날은 quadrant가 null인 구간이 된다. */
export function stateRuns(points: ScorePointResponse[]): StateRun[] {
  const runs: StateRun[] = []
  points.forEach(({ quadrant }, index) => {
    const last = runs.at(-1)
    if (last?.quadrant === quadrant) last.length += 1
    else runs.push({ quadrant, start: index, length: 1 })
  })
  return runs
}

/** 점수 흐름의 제목. 상태를 모르는 날은 건너뛰고 앞뒤로 아는 상태끼리 비교한다. */
export function stateChangeTitle(points: ScorePointResponse[]): string {
  const known = points.flatMap(({ quadrant }) => quadrant ?? [])
  const changes = known.filter((quadrant, index) => index > 0 && quadrant !== known[index - 1]).length
  return `${points.length}거래일 동안 상태가 ${changes > 0 ? `${changes}번 바뀌었습니다` : '바뀌지 않았습니다'}`
}

/** 0~100 값을 100x100 좌표의 SVG path로 바꾼다. 점은 하루 칸의 가운데에 놓고, 값이 없는 날에서는 선을 끊는다. */
export function scoreLinePath(values: (number | null)[]): string {
  let path = ''
  let drawing = false
  values.forEach((value, index) => {
    if (value == null) {
      drawing = false
      return
    }
    path += `${drawing ? 'L' : 'M'}${dayCenter(index, values.length).toFixed(2)} ${(100 - value).toFixed(2)}`
    drawing = true
  })
  return path
}

/** 하루 칸의 가운데 위치(%). */
export function dayCenter(index: number, count: number): number {
  return ((index + 0.5) / count) * 100
}

export interface TrailPoint {
  scoreDate: string
  trendScore: number
  meanReversionScore: number
}

/** 이동 경로에 찍을 최근 점들 - 두 점수가 모두 있는 날만 남긴다. 최신일 점수가 비면 마지막 점을 "지금"이라 할 수 없어 비운다. */
export function recentTrail(points: ScorePointResponse[]): TrailPoint[] {
  const latest = points.at(-1)
  if (latest?.trendScore == null || latest.meanReversionScore == null) return []
  return points
    .slice(-TRAIL_DAYS)
    .flatMap(({ scoreDate, trendScore, meanReversionScore }) =>
      trendScore == null || meanReversionScore == null ? [] : [{ scoreDate, trendScore, meanReversionScore }],
    )
}
