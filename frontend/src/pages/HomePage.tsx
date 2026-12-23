import { useState } from 'react'
import { useAuth } from '../auth/useAuth'
import { useIsAdmin } from '../hooks/useIsAdmin'
import { useRemoveWatchlist, useWatchlistQuery } from '../hooks/queries/useWatchlist'
import { useWatchlistGroupsQuery } from '../hooks/queries/useWatchlistGroups'
import { MarketIndexRow } from '../components/home/MarketIndexRow'
import { RankingTable, type Scope, type SortKey } from '../components/home/RankingTable'
import { RankingHeader } from '../components/home/RankingHeader'
import { SignalMapCard } from '../components/home/SignalMapCard'
import { AddToWatchlistGroupPicker } from '../components/home/AddToWatchlistGroupPicker'
import { rankingFilterStorage } from '../storage/rankingFilterStorage'

export function HomePage() {
  const { isAuthenticated } = useAuth()
  const { isAdmin } = useIsAdmin()
  const watchlistQuery = useWatchlistQuery(isAuthenticated)
  const groupsQuery = useWatchlistGroupsQuery(isAuthenticated)
  const removeWatchlist = useRemoveWatchlist()
  const [addTargetStockCode, setAddTargetStockCode] = useState<string | null>(null)
  const [scope, setScopeState] = useState<Scope>(() => rankingFilterStorage.read().scope)

  const [sortKey, setSortKeyState] = useState<SortKey>(() => rankingFilterStorage.read().sortKey)
  const [quadrantFilter, setQuadrantFilter] = useState<string | null>(null)
  // 시세 정렬(ADMIN)에는 사분면 필터가 걸리지 않으므로 지도에도 선택을 표시하지 않는다.
  const mapSelection = !isAdmin || sortKey === 'score' ? quadrantFilter : null

  // 국내/해외는 제목·지도·랭킹이 함께 따른다.
  function setScope(next: Scope) {
    setScopeState(next)
    rankingFilterStorage.write({ ...rankingFilterStorage.read(), scope: next })
  }

  function setSortKey(next: SortKey) {
    setSortKeyState(next)
    rankingFilterStorage.write({ ...rankingFilterStorage.read(), sortKey: next })
  }

  // 지도에서 같은 구역을 다시 누르면 해제한다. 관리자가 시세 정렬을 보고 있었다면 스코어 랭킹으로 바꿔야 필터가 보인다.
  function selectOnMap(quadrant: string) {
    setQuadrantFilter(quadrant === mapSelection ? null : quadrant)
    if (isAdmin) setSortKey('score')
  }

  const watchlist = isAuthenticated ? (watchlistQuery.data ?? []) : []
  const watchlistGroups = isAuthenticated ? (groupsQuery.data ?? []) : []
  const watchlistCodes = new Set(watchlist.map((item) => item.stockCode))

  // 관심종목 등록은 항상 그룹 지정이 필요하다("미분류" 폐지) - 삭제는
  // 바로 처리하되, 추가는 그룹 선택 모달을 띄운다.
  function toggleWatch(stockCode: string) {
    if (watchlistCodes.has(stockCode)) {
      removeWatchlist.mutate(stockCode)
    } else {
      setAddTargetStockCode(stockCode)
    }
  }

  return (
    <div className="space-y-4">
      {isAdmin && <MarketIndexRow />}
      <RankingHeader scope={scope} onScopeChange={setScope} />
      <SignalMapCard
        scope={scope}
        selectedQuadrant={mapSelection}
        onSelectQuadrant={selectOnMap}
        watchlistCodes={watchlistCodes}
      />
      <RankingTable
        scope={scope}
        sortKey={sortKey}
        onSortKeyChange={setSortKey}
        quadrantFilter={quadrantFilter}
        onQuadrantFilterChange={setQuadrantFilter}
        watchlistCodes={watchlistCodes}
        onToggleWatch={toggleWatch}
      />
      <p className="px-4 py-3 text-center text-xs leading-relaxed text-gray-500">
        퀀트라임에서 제공되는 스코어·코멘트는 투자 판단을 위한 단순 참고용 정보이며, 투자 제안이나 종목 추천이 아닙니다.
        <br />
        투자 판단과 그 책임은 본인에게 있습니다.
      </p>
      {addTargetStockCode && (
        <AddToWatchlistGroupPicker
          stockCode={addTargetStockCode}
          groups={watchlistGroups}
          onClose={() => setAddTargetStockCode(null)}
        />
      )}
    </div>
  )
}
