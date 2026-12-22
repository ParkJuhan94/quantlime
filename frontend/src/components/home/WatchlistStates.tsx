import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from '../../auth/useAuth'
import { useWatchlistStatesQuery } from '../../hooks/queries/useDashboardScores'
import { useIsPremium } from '../../hooks/queries/useSubscription'
import { isQuadrantChanged, sortChangedFirst } from '../../utils/watchlistState'
import type { WatchlistStateResponse } from '../../types/score'
import { QuadrantSquare } from '../score/QuadrantSquare'
import type { Scope } from './RankingTable'

// 접힌 상태에서 보여줄 칸 수 - 카드가 좁으면(2열) 4칸, 넓으면(4열) 8칸으로 두 줄씩이다.
const COMPACT_LIMIT = 4
const WIDE_LIMIT = 8

function StateCell({ state, className }: { state: WatchlistStateResponse; className: string }) {
  return (
    <Link
      to={`/stocks/${state.stockCode}`}
      className={`items-center gap-3 rounded-lg p-1 hover:bg-gray-50 ${className}`}
    >
      <QuadrantSquare trendScore={state.trendScore} meanReversionScore={state.meanReversionScore} />
      <span className="min-w-0">
        <span className="block truncate text-sm font-semibold text-gray-900">{state.stockName}</span>
        <span className="block text-[13px] text-gray-900">{state.quadrant ?? '점수 없음'}</span>
        {state.quadrant && (
          <span className={`block text-xs ${isQuadrantChanged(state) ? 'font-medium text-gray-700' : 'text-gray-400'}`}>
            {state.previousQuadrant == null
              ? '직전 기록 없음'
              : isQuadrantChanged(state)
                ? `직전 ${state.previousQuadrant}`
                : '직전 거래일과 같음'}
          </span>
        )}
      </span>
    </Link>
  )
}

// 관심종목의 상태(사분면)가 직전 거래일에서 어떻게 바뀌었는지 - 로그인한 구독자(또는 공개 체험 모드)에게만 보인다.
export function WatchlistStates({ scope }: { scope: Scope }) {
  const { isAuthenticated } = useAuth()
  const { hasPremiumAccess } = useIsPremium()
  const enabled = isAuthenticated && hasPremiumAccess
  const query = useWatchlistStatesQuery(scope, enabled)
  const [expanded, setExpanded] = useState(false)

  if (!enabled) return null

  const states = sortChangedFirst(query.data ?? [])

  return (
    <section className="@container rounded-2xl border border-gray-100 bg-white p-4">
      <h2 className="text-base font-semibold text-gray-900">내 관심종목</h2>
      {query.isLoading && <p className="mt-3 text-sm text-gray-400">불러오는 중...</p>}
      {query.isError && <p className="mt-3 text-sm text-gray-400">관심종목 상태를 불러오지 못했어요.</p>}
      {query.isSuccess && states.length === 0 && (
        <p className="mt-3 text-sm text-gray-400">
          {scope === 'domestic' ? '국내' : '해외'} 관심종목을 추가하면 상태 변화를 여기서 볼 수 있어요.
        </p>
      )}
      {states.length > 0 && (
        <div className="mt-3 grid grid-cols-2 gap-3 @2xl:grid-cols-4">
          {states.map((state, index) => (
            <StateCell
              key={state.stockCode}
              state={state}
              className={
                expanded || index < COMPACT_LIMIT ? 'flex' : index < WIDE_LIMIT ? 'hidden @2xl:flex' : 'hidden'
              }
            />
          ))}
        </div>
      )}
      {states.length > COMPACT_LIMIT && (
        <button
          type="button"
          onClick={() => setExpanded((prev) => !prev)}
          aria-expanded={expanded}
          className={`mt-2 w-full rounded-lg py-1.5 text-xs font-semibold text-gray-700 hover:bg-gray-50 ${
            states.length > WIDE_LIMIT ? '' : '@2xl:hidden'
          }`}
        >
          {expanded ? '접기' : `모두 보기 (${states.length})`}
        </button>
      )}
    </section>
  )
}
