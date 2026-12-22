import type { ScorePointResponse } from '../types/score'
import { daysAgo } from './dateFilter'
import { formatScoreDate } from './scoreFormat'

export const SCORE_HISTORY_DAYS = 60
export const TRAIL_DAYS = 20

// 최신 산출일이 이보다 오래된 종목(거래정지 등)은 "며칠째"를 말하지 않는다 - 백엔드
// ScoreService.STATE_CHANGE_MAX_STALENESS_DAYS와 같은 값으로 유지할 것.
const MAX_STALENESS_DAYS = 4

/** 현재 상태가 며칠째이고 어디서 바뀌었는지 한 줄로 만든다. 말할 수 있는 것이 없으면 null. */
export function describeStateDuration(points: ScorePointResponse[]): string | null {
  const latest = points.at(-1)
  if (!latest?.quadrant || daysAgo(latest.scoreDate) > MAX_STALENESS_DAYS) return null

  const previousIndex = points.findLastIndex((point) => point.quadrant !== latest.quadrant)
  if (previousIndex === -1) {
    return points.length >= SCORE_HISTORY_DAYS ? `${SCORE_HISTORY_DAYS}거래일 넘게 같은 상태` : null
  }

  const days = points.length - 1 - previousIndex
  const since = formatScoreDate(points[previousIndex + 1].scoreDate)
  const previous = points[previousIndex].quadrant
  return previous ? `${days}거래일째 · ${since} ${previous}에서 바뀜` : `${days}거래일째 · ${since}부터`
}

/** 0~100 값을 100x100 좌표의 SVG path로 바꾼다. 값이 없는 날에서는 선을 끊는다. */
export function scoreLinePath(values: (number | null)[]): string {
  const stepX = 100 / Math.max(values.length - 1, 1)
  let path = ''
  let drawing = false
  values.forEach((value, index) => {
    if (value == null) {
      drawing = false
      return
    }
    path += `${drawing ? 'L' : 'M'}${(index * stepX).toFixed(2)} ${(100 - value).toFixed(2)}`
    drawing = true
  })
  return path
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
