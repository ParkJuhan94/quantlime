export type Stance = 'OPTIMISTIC' | 'NEUTRAL' | 'PESSIMISTIC'

export interface ExpertOpinionSource {
  program: string
  videoId: string
  seconds: number[]
}

export interface ExpertOpinion {
  name: string
  stance: Stance
  stanceLabel: string
  saidAt: string
  headline: string
  pointLabel: string
  point: string
  details: string[]
  sources: ExpertOpinionSource[]
}

export interface ExpertOpinionDay {
  // 저장된 의견이 하나도 없으면 null
  date: string | null
  // 의견이 있는 앞뒤 날짜(주말처럼 비어 있는 날은 건너뛴다)
  previousDate: string | null
  nextDate: string | null
  summaries: { label: string; text: string }[]
  opinions: ExpertOpinion[]
}
