import { apiClient } from './client'
import type { ExpertOpinionDay } from '../types/expertOpinion'

/** date를 주지 않으면 가장 최근 날짜를 돌려준다. */
export async function getExpertOpinionDay(date?: string): Promise<ExpertOpinionDay> {
  const { data } = await apiClient.get<ExpertOpinionDay>('/api/expert-opinions', { params: { date } })
  return data
}
