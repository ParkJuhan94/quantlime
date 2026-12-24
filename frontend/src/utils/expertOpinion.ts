import type { ExpertOpinion, Stance } from '../types/expertOpinion'

export const STANCES: { key: Stance; label: string }[] = [
  { key: 'OPTIMISTIC', label: '낙관' },
  { key: 'NEUTRAL', label: '중립' },
  { key: 'PESSIMISTIC', label: '비관' },
]

export interface StanceGroup {
  key: Stance
  label: string
  names: string[]
}

export function groupByStance(opinions: ExpertOpinion[]): StanceGroup[] {
  return STANCES.map(({ key, label }) => ({
    key,
    label,
    names: opinions.filter((opinion) => opinion.stance === key).map((opinion) => opinion.name),
  }))
}

/** 그날 의견이 어디로 모였는지 한 문장으로 말한다. 가장 많은 쪽이 둘 이상이면 인원을 나란히 적는다. */
export function opinionTitle(groups: StanceGroup[]): string {
  const present = groups.filter((group) => group.names.length > 0)
  const total = present.reduce((sum, group) => sum + group.names.length, 0)
  const most = Math.max(0, ...present.map((group) => group.names.length))
  const leaders = present.filter((group) => group.names.length === most)

  if (total === 0) return '전문가 의견'
  if (present.length === 1) {
    return total === 1
      ? `${present[0].names[0]}의 의견은 ${present[0].label}입니다`
      : `${total}명 모두 ${present[0].label}입니다`
  }
  if (leaders.length > 1) {
    return `${present.map((group) => `${group.label} ${group.names.length}명`).join(', ')}입니다`
  }
  return `${total}명 중 ${most}명이 ${leaders[0].label}입니다`
}

/** 영상 속 시각을 유튜브와 같은 모양으로 적는다. 180 → 3:00, 3662 → 1:01:02 */
export function formatVideoTime(seconds: number): string {
  const pad = (value: number) => String(value).padStart(2, '0')
  const hours = Math.floor(seconds / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  const rest = pad(seconds % 60)
  return hours > 0 ? `${hours}:${pad(minutes)}:${rest}` : `${minutes}:${rest}`
}

export function videoUrlAt(videoId: string, seconds: number): string {
  return `https://www.youtube.com/watch?v=${encodeURIComponent(videoId)}&t=${seconds}s`
}
