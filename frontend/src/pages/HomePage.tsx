import { useRef, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useAuth } from '../auth/useAuth'
import { useIsAdmin } from '../hooks/useIsAdmin'
import { useScoreMapQuery } from '../hooks/queries/useDashboardScores'
import { useIsPremium } from '../hooks/queries/useSubscription'
import { useRemoveWatchlist, useWatchlistQuery } from '../hooks/queries/useWatchlist'
import { useWatchlistGroupsQuery } from '../hooks/queries/useWatchlistGroups'
import { MarketIndexRow } from '../components/home/MarketIndexRow'
import { RankingTable, type Scope, type SortKey } from '../components/home/RankingTable'
import { RankingHeader } from '../components/home/RankingHeader'
import { SignalMap } from '../components/home/SignalMap'
import { AddToWatchlistGroupPicker } from '../components/home/AddToWatchlistGroupPicker'
import { rankingFilterStorage } from '../storage/rankingFilterStorage'
import { QUADRANT_CODES, quadrantFromCode } from '../utils/quadrantStyle'

export function HomePage() {
  const { isAuthenticated } = useAuth()
  const { isAdmin } = useIsAdmin()
  const watchlistQuery = useWatchlistQuery(isAuthenticated)
  const groupsQuery = useWatchlistGroupsQuery(isAuthenticated)
  const removeWatchlist = useRemoveWatchlist()
  const [addTargetStockCode, setAddTargetStockCode] = useState<string | null>(null)
  // 고른 구역은 주소에 담아, 종목을 보고 돌아오거나 주소를 공유해도 같은 목록이 열리게 한다. 국내·해외도 함께 담아야 같은 목록이 된다.
  const [searchParams, setSearchParams] = useSearchParams()
  const quadrantFilter = quadrantFromCode(searchParams.get('state'))
  const [storedScope, setStoredScope] = useState<Scope>(() => rankingFilterStorage.read().scope)
  const scopeParam = searchParams.get('scope')
  const scope: Scope = scopeParam === 'domestic' || scopeParam === 'overseas' ? scopeParam : storedScope

  const [sortKey, setSortKeyState] = useState<SortKey>(() => rankingFilterStorage.read().sortKey)
  const [highlightedCode, setHighlightedCode] = useState<string | null>(null)
  const mapRef = useRef<HTMLDivElement>(null)
  const listRef = useRef<HTMLDivElement>(null)

  const { hasPremiumAccess } = useIsPremium()
  const mapQuery = useScoreMapQuery(scope, hasPremiumAccess)
  // 요청이 실패하거나 점수가 없으면(잠금 포함) 지도 없이 목록만 넓게 보여준다.
  const showMap = mapQuery.isLoading || (mapQuery.data?.quadrants.some(({ count }) => count > 0) ?? false)
  // 시세 정렬(ADMIN)에는 사분면 필터가 걸리지 않으므로 지도에도 선택을 표시하지 않는다.
  const mapSelection = !isAdmin || sortKey === 'score' ? quadrantFilter : null

  function updateParams(quadrant: string | null, nextScope: Scope) {
    // 구역을 바꿀 때마다 뒤로 가기 기록이 쌓이지 않게 주소만 바꾼다.
    setSearchParams(quadrant ? { state: QUADRANT_CODES[quadrant], scope: nextScope } : {}, { replace: true })
  }

  // 구역 선택이 풀리면 주소에서 국내·해외도 빠지므로, 보던 시장을 저장값으로 옮겨 둔다.
  function setQuadrantFilter(quadrant: string | null) {
    setStoredScope(scope)
    updateParams(quadrant, scope)
  }

  // 국내/해외는 제목·지도·랭킹이 함께 따른다.
  function setScope(next: Scope) {
    setStoredScope(next)
    updateParams(quadrantFilter, next)
    rankingFilterStorage.write({ ...rankingFilterStorage.read(), scope: next })
  }

  function setSortKey(next: SortKey) {
    setSortKeyState(next)
    rankingFilterStorage.write({ ...rankingFilterStorage.read(), sortKey: next })
  }

  // 지도에서 같은 구역을 다시 누르면 해제한다. 관리자가 시세 정렬을 보고 있었다면 스코어 랭킹으로 바꿔야 필터가 보인다.
  function selectOnMap(quadrant: string) {
    const next = quadrant === mapSelection ? null : quadrant
    setQuadrantFilter(next)
    if (isAdmin) setSortKey('score')
    // 좁은 화면은 목록이 지도 아래에 있어, 고른 결과가 보이도록 목록으로 옮긴다.
    const map = mapRef.current
    const list = listRef.current
    if (next && map && list && list.getBoundingClientRect().top >= map.getBoundingClientRect().bottom) {
      const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
      list.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth' })
    }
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
    <div className="@container space-y-5">
      <RankingHeader scope={scope} onScopeChange={setScope} scoreMap={mapQuery.data} isLoading={mapQuery.isLoading} />
      {/* 화면 폭이 아니라 본문 폭 기준 - 사이드패널을 펼쳐 좁아지면 지도 아래에 목록을 놓는다. */}
      <div
        className={`grid items-start gap-x-12 gap-y-6 ${showMap ? '@min-[900px]:grid-cols-[minmax(0,7fr)_minmax(0,8fr)]' : ''}`}
      >
        {showMap && (
          <div ref={mapRef} className="@min-[900px]:sticky @min-[900px]:top-4">
            <SignalMap
              scoreMap={mapQuery.data}
              selectedQuadrant={mapSelection}
              onSelectQuadrant={selectOnMap}
              highlightedCode={highlightedCode}
              watchlistCodes={watchlistCodes}
            />
          </div>
        )}
        <div ref={listRef} className="scroll-mt-4">
          <RankingTable
            scope={scope}
            sortKey={sortKey}
            onSortKeyChange={setSortKey}
            quadrantFilter={quadrantFilter}
            quadrantCount={mapQuery.data?.quadrants.find(({ quadrant }) => quadrant === quadrantFilter)?.count ?? null}
            onClearQuadrant={() => setQuadrantFilter(null)}
            onRetry={() => {
              // 서버가 잠깐 멈췄다면 지도도 함께 실패해 화면에서 빠져 있다.
              if (mapQuery.isError) void mapQuery.refetch()
            }}
            onHighlight={setHighlightedCode}
            watchlistCodes={watchlistCodes}
            onToggleWatch={toggleWatch}
          />
        </div>
      </div>
      {/* 관리자에게만 보이는 섹션은 모두에게 보이는 섹션 아래에 둔다. */}
      {isAdmin && <MarketIndexRow />}
      <p className="px-4 py-3 text-center text-xs leading-relaxed text-gray-600">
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
