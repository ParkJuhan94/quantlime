import type { Period, Scope, ScoreSort, SortKey } from '../components/home/RankingTable'

const KEY = 'ql_ranking_filter'

interface RankingFilter {
  scope: Scope
  sortKey: SortKey
  // 스코어 랭킹의 정렬(종합 순위/1주 변화). period는 시세 정렬(ADMIN)의 기간 선택에만 쓴다.
  scoreSort: ScoreSort
  period: Period
  watchlistOnly: boolean
}

const DEFAULT_FILTER: RankingFilter = {
  scope: 'domestic',
  sortKey: 'gainers',
  scoreSort: 'rank',
  period: '실시간',
  watchlistOnly: false,
}

function read(): RankingFilter {
  const raw = localStorage.getItem(KEY)
  if (!raw) return DEFAULT_FILTER
  try {
    const stored = { ...DEFAULT_FILTER, ...JSON.parse(raw) }
    // '전체' 탭을 없애기 전에 저장된 값은 국내로 읽는다(그 탭도 급상승 등은 국내 데이터를 보여줬다).
    return stored.scope === 'overseas' ? stored : { ...stored, scope: 'domestic' }
  } catch {
    return DEFAULT_FILTER
  }
}

function write(filter: RankingFilter): void {
  localStorage.setItem(KEY, JSON.stringify(filter))
}

export const rankingFilterStorage = {
  read,
  write,
}
