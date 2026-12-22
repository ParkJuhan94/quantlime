import { useDashboardScoresQuery } from '../../hooks/queries/useDashboardScores'
import { useIsPremium } from '../../hooks/queries/useSubscription'
import { useIsAdmin } from '../../hooks/useIsAdmin'
import { formatScoreDate } from '../../utils/scoreFormat'
import type { Scope } from './RankingTable'

const SCOPE_OPTIONS: { key: Scope; label: string }[] = [
  { key: 'domestic', label: '국내' },
  { key: 'overseas', label: '해외' },
]

export function RankingHeader({ scope, onScopeChange }: { scope: Scope; onScopeChange: (scope: Scope) => void }) {
  const { isAdmin } = useIsAdmin()
  const { hasPremiumAccess } = useIsPremium()
  // 기준일은 랭킹 기본 조회와 같은 쿼리키라 추가 요청 없이 캐시를 같이 쓴다. 날짜가 없으면 날짜 없이 안내만 쓴다.
  const scoreQuery = useDashboardScoresQuery(false, 50, scope, hasPremiumAccess, 'realtime')
  const latestDate = (scoreQuery.data ?? []).reduce(
    (latest, row) => (row.scoreDate > latest ? row.scoreDate : latest),
    '',
  )

  return (
    <div className="flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-xl font-bold tracking-tight text-gray-900 md:text-2xl">
          {scope === 'domestic' ? '국내' : '해외'} 종목 {isAdmin ? '랭킹' : '스코어 랭킹'}
        </h1>
        <p className="mt-1 text-xs text-gray-500">
          {latestDate && `${formatScoreDate(latestDate)} ${scope === 'domestic' ? '종가' : '시세'} 기준 · `}스코어는
          매일 장 마감 뒤 한 번 계산
        </p>
      </div>
      <div className="flex rounded-xl bg-gray-200 p-1">
        {SCOPE_OPTIONS.map((option) => (
          <button
            key={option.key}
            type="button"
            onClick={() => onScopeChange(option.key)}
            aria-pressed={scope === option.key}
            className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
              scope === option.key ? 'bg-white text-gray-900 shadow-sm' : 'text-gray-500'
            }`}
          >
            {option.label}
          </button>
        ))}
      </div>
    </div>
  )
}
