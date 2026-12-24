import { Link, useNavigate } from 'react-router-dom'
import { useState } from 'react'
import { StockLogo } from '../common/StockLogo'
import { changeRateColorClass, formatChangeRate, formatPrice, formatTradingAmount } from '../../utils/priceFormat'
import { isLivePriceFresh } from '../../utils/livePrice'
import { formatScore } from '../../utils/scoreFormat'
import { QUADRANT_CODES } from '../../utils/quadrantStyle'
import { buildStockLogoUrl } from '../../utils/stockLogo'
import type { RankingPeriodCode } from '../../api/market'
import { useMarketRankingQuery } from '../../hooks/queries/useMarketRanking'
import { useDashboardScoresQuery } from '../../hooks/queries/useDashboardScores'
import { useStockPriceSocket } from '../../hooks/useStockPriceSocket'
import { useStockPricesQuery } from '../../hooks/queries/useStockPrices'
import { useFlashOnChange } from '../../hooks/useFlashOnChange'
import { rankingFilterStorage } from '../../storage/rankingFilterStorage'
import { useAuth } from '../../auth/useAuth'
import { useIsAdmin } from '../../hooks/useIsAdmin'
import { useIsPremium } from '../../hooks/queries/useSubscription'
import { PremiumGate } from '../common/PremiumGate'
import { openStockDetail } from './openStockDetail'
import { ScoreRankingSkeletonTable, ScoreRankingTable, type ScoreRow } from './ScoreRankingTable'
import { BODY_ROW, HEAD_ROW } from './rankingStyles'
import { SegmentTabs } from './SegmentTabs'
import { WatchButton } from './WatchButton'

interface RankingTableProps {
  scope: Scope
  sortKey: SortKey
  onSortKeyChange: (sortKey: SortKey) => void
  quadrantFilter: string | null
  // 고른 상태의 전체 종목 수. 지도 자료가 없으면 null이다.
  quadrantCount: number | null
  onClearQuadrant: () => void
  // 스코어를 다시 불러올 때 함께 실패한 화면(지도)도 다시 부르게 알린다.
  onRetry: () => void
  onHighlight: (stockCode: string | null) => void
  watchlistCodes: Set<string>
  onToggleWatch: (stockCode: string) => void
}

export type Scope = 'domestic' | 'overseas'
export type SortKey = 'score' | 'amount' | 'gainers' | 'losers'
export type Period = '실시간' | '1일' | '1주일' | '1개월' | '3개월' | '6개월' | '1년'
export type ScoreSort = 'rank' | 'week'

// 스코어 랭킹은 ScoreRankingTable(두 점수 막대·상태), 시세 정렬(ADMIN)은 이 파일의 표를 쓴다.
const SORT_OPTIONS: { key: SortKey; label: string }[] = [
  { key: 'score', label: '스코어' },
  { key: 'amount', label: '거래대금' },
  { key: 'gainers', label: '급상승' },
  { key: 'losers', label: '급하락' },
]

// 드롭다운 라벨 → 백엔드 period 코드(RankingPeriod.code, 토스 랭킹 duration과 1:1).
const PERIOD_CODES: Record<Period, RankingPeriodCode> = {
  실시간: 'realtime',
  '1일': '1d',
  '1주일': '1w',
  '1개월': '1mo',
  '3개월': '3mo',
  '6개월': '6mo',
  '1년': '1y',
}

// 서버 RankingRealtimeTargetResolver.TOP_ROWS_PER_TAB과 같은 값이어야 한다.
const LIVE_TOP_ROWS = 10

// 두 랭킹 API의 서버 측 상한(@Max(50), MarketController/ScoreController)과 같은 값이다.
// 시세 정렬이 보여주는 최대 종목 수이자, 스코어 랭킹을 한 번에 불러오는 종목 수다.
const MAX_ROWS = 50

const PERIOD_OPTIONS: Period[] = ['실시간', '1일', '1주일', '1개월', '3개월', '6개월', '1년']

// 시세가 없는 화면의 스코어 랭킹은 하루 한 번만 바뀌어 "실시간" 같은 기간 대신 정렬 두 가지만 둔다.
const SCORE_SORT_OPTIONS: { key: ScoreSort; label: string }[] = [
  { key: 'rank', label: '종합 순위' },
  { key: 'week', label: '1주 변화' },
]

interface DisplayRow {
  stockCode: string
  stockName: string
  logoUrl: string
  overseas: boolean
  price: number | null
  changeRate: number | null
  currency: 'KRW' | 'USD' | null
  tradingAmount: number | null
  compositeScore?: number | null
  // 2026-08-01 추가 - 로컬 stock 테이블에 없는 종목(해외 랭킹 상위권이
  // 백테스트 유니버스 밖인 경우)은 상세페이지/관심종목 등록이 둘 다
  // 404가 나므로 클릭·하트를 막는다.
  detailAvailable: boolean
}

// 지도 옆 목록 폭(약 640px)에서 보이고, 좁아지면 숨는 열.
const WIDE_ONLY = 'hidden @min-[560px]:table-cell'

function RankingRow({
  row,
  index,
  showPrices,
  isWatched,
  onToggleWatch,
  onHighlight,
}: {
  row: DisplayRow
  index: number
  showPrices: boolean
  isWatched: boolean
  onToggleWatch: (stockCode: string) => void
  onHighlight: (stockCode: string | null) => void
}) {
  const navigate = useNavigate()
  const isFlashing = useFlashOnChange(row.changeRate)
  const flashClass = isFlashing
    ? row.changeRate != null && row.changeRate > 0
      ? 'bg-red-100'
      : 'bg-blue-100'
    : 'bg-transparent'

  // detailAvailable=false(로컬 stock 테이블에 없는 해외 랭킹 종목)면
  // 진입을 막는다 - 상세페이지의 종목상세/현재가/차트 API가 전부
  // getStockByCode를 거쳐 항상 404가 나므로(2026-08-01, ST_000 반복
  // 발생을 계기로 발견).
  function handleRowClick(event: React.MouseEvent) {
    if (!row.detailAvailable) {
      return
    }
    openStockDetail(event, navigate, row.stockCode)
  }

  return (
    <tr
      onClick={handleRowClick}
      title={row.detailAvailable ? undefined : '상세 페이지 미지원 종목'}
      onMouseEnter={() => onHighlight(row.stockCode)}
      onMouseLeave={() => onHighlight(null)}
      onFocus={() => onHighlight(row.stockCode)}
      onBlur={() => onHighlight(null)}
      className={`${BODY_ROW} ${row.detailAvailable ? 'cursor-pointer' : 'opacity-60'}`}
    >
      <td className="text-sm tabular-nums text-gray-600">{index + 1}</td>
      <td>
        <div className="flex items-center gap-2.5">
          <StockLogo
            logoUrl={row.logoUrl}
            stockName={row.stockName}
            overseas={row.overseas}
            className="h-[26px] w-[26px]"
          />
          <p className="min-w-0 break-keep wrap-anywhere text-[15px] font-semibold leading-snug text-gray-900">
            {row.detailAvailable ? (
              <Link to={`/stocks/${row.stockCode}`} onClick={(event) => event.stopPropagation()}>
                {row.stockName}
              </Link>
            ) : (
              row.stockName
            )}
          </p>
        </div>
      </td>
      {showPrices && (
        <>
          <td className="whitespace-nowrap pl-2 text-right text-[15px] font-medium tabular-nums text-gray-900">
            {formatPrice(row.price, row.currency ?? 'KRW')}
            {/* 좁은 화면에서는 등락률 열 대신 현재가 아래에 붙인다 - 표가 옆으로 잘리지 않게 한다. */}
            <span className={`block text-xs font-normal @min-[560px]:hidden ${changeRateColorClass(row.changeRate)}`}>
              {formatChangeRate(row.changeRate)}
            </span>
          </td>
          <td className={`text-right tabular-nums ${WIDE_ONLY}`}>
            <span
              className={`rounded px-1.5 py-0.5 text-sm transition-colors duration-[1500ms] ${changeRateColorClass(row.changeRate)} ${flashClass}`}
            >
              {formatChangeRate(row.changeRate)}
            </span>
          </td>
          <td className="whitespace-nowrap pl-2 text-right text-sm tabular-nums text-gray-900">
            {row.tradingAmount != null ? formatTradingAmount(row.tradingAmount, row.currency ?? 'KRW') : '-'}
          </td>
        </>
      )}
      <td className={`text-right text-[15px] font-medium tabular-nums text-gray-900 ${WIDE_ONLY}`}>
        {row.compositeScore != null ? formatScore(row.compositeScore) : '-'}
      </td>
      <td>
        {/* detailAvailable=false면 관심종목 등록도 내부적으로 getStockByCode를 거쳐 똑같이
            404가 나므로 함께 비활성화한다. */}
        <WatchButton
          stockCode={row.stockCode}
          isWatched={isWatched}
          disabled={!row.detailAvailable}
          onToggleWatch={onToggleWatch}
        />
      </td>
    </tr>
  )
}

export function RankingTable({
  scope,
  sortKey: storedSortKey,
  onSortKeyChange,
  quadrantFilter,
  quadrantCount,
  onClearQuadrant,
  onRetry,
  onHighlight,
  watchlistCodes,
  onToggleWatch,
}: RankingTableProps) {
  // 마지막으로 고른 필터를 기억해뒀다가 다음 방문에도 그대로 유지한다
  // (2026-07-16, 새로고침마다 초기화되는 게 불편하다는 피드백).
  const [period, setPeriodState] = useState<Period>(() => rankingFilterStorage.read().period)
  const [scoreSort, setScoreSortState] = useState<ScoreSort>(() => rankingFilterStorage.read().scoreSort)
  const [watchlistOnly, setWatchlistOnlyState] = useState<boolean>(() => rankingFilterStorage.read().watchlistOnly)
  const { isAuthenticated } = useAuth()
  const { hasPremiumAccess: isPremium, isResolving } = useIsPremium()
  // 시세(현재가·등락률·거래대금)와 시세 기준 정렬은 관리자만 본다 - 그 외에는 저장된 필터와 무관하게 스코어 랭킹만 보여주고
  // 시세 요청도 보내지 않는다(useIsAdmin 참고).
  const { isAdmin: showPrices, isLoading: isRoleLoading } = useIsAdmin()
  const sortKey: SortKey = showPrices ? storedSortKey : 'score'

  // scope와 sortKey는 HomePage가 들고 저장한다 - 덮어쓰지 않도록 저장값을 다시 읽어 바꾼 항목만 갱신한다.
  function setScoreSort(next: ScoreSort) {
    setScoreSortState(next)
    rankingFilterStorage.write({ ...rankingFilterStorage.read(), scoreSort: next })
  }
  function setPeriod(next: Period) {
    setPeriodState(next)
    rankingFilterStorage.write({ ...rankingFilterStorage.read(), period: next })
  }
  function setWatchlistOnly(next: boolean) {
    setWatchlistOnlyState(next)
    rankingFilterStorage.write({ ...rankingFilterStorage.read(), watchlistOnly: next })
  }

  const isRealMode = sortKey === 'gainers' || sortKey === 'losers' || sortKey === 'amount'
  const isScoreMode = sortKey === 'score'
  const periodCode = PERIOD_CODES[period]
  // 시세 정렬의 실시간/1일은 "오늘" 기준이고, 그 이상은 기간 시작 대비 변화 기준이다.
  const isLongPeriod = periodCode !== 'realtime' && periodCode !== '1d'
  // 스코어/급상승/급하락/거래대금 4개 필터 전부 "관심종목만/전체" 토글을
  // 공통으로 둔다(2026-07-18 피드백에서 스코어·급상승·급하락까지 우선
  // 통합했고, 2026-07-19 피드백으로 거래대금도 동일하게 맞춤). 스코어
  // 탭도 scope(국내/해외)를 그대로 넘긴다 - 예전엔 scope와 무관하게
  // 항상 전체를 섞어 정렬해, 국내/해외 스코어 분포 차이 때문에 상위 N개가
  // 한쪽 시장으로만 쏠리는 버그가 있었다(2026-07-30 수정).
  const showWatchlistOnlyToggle = isAuthenticated
  const effectiveWatchlistOnly = showWatchlistOnlyToggle && watchlistOnly

  const rankingQuery = useMarketRankingQuery(
    scope,
    sortKey === 'gainers' || sortKey === 'losers' || sortKey === 'amount' ? sortKey : 'gainers',
    MAX_ROWS,
    isRealMode,
    effectiveWatchlistOnly,
    periodCode,
  )
  // 스코어 탭이 아니거나 구독자가 아니면 요청 자체를 보내지 않는다
  // (PremiumGate 참고 - 잠겨 있을 때 network 탭에 값이 안 남아야 한다).
  const scoreQuery = useDashboardScoresQuery(
    effectiveWatchlistOnly,
    MAX_ROWS,
    scope,
    isScoreMode && isPremium && !isRoleLoading,
    scoreSort === 'week' ? '1w' : 'realtime',
    quadrantFilter ? QUADRANT_CODES[quadrantFilter] : undefined,
  )
  const scoreStockCodes =
    showPrices && isScoreMode && isPremium
      ? // 현재가는 종목마다 5초에 한 번씩 요청하므로, 더 보기로 늘어난 종목까지 부르지 않는다.
        (scoreQuery.data ?? []).slice(0, MAX_ROWS).map((item) => item.stockCode)
      : []
  // WebSocket 실시간 브로드캐스트는 장중에만 오므로 소켓만 쓰면 장마감엔
  // 현재가/등락률이 전부 "-"로 보인다(AppSidePanel에서 이미 한 번 겪은
  // 문제와 동일 - 2026-07-16). REST 폴링을 베이스라인으로 깔고 실시간
  // 푸시가 오면 그걸 우선시하는 이중 소스 패턴을 여기도 동일하게 적용.
  const scoreSocketPrices = useStockPriceSocket(scoreStockCodes)
  const scoreRestPrices = useStockPricesQuery(scoreStockCodes)
  // 급상승/급하락/거래대금 탭은 상위 행만 토스 체결 웹소켓으로 현재가·등락률을 덮어쓴다(서버의
  // TossRealtimeTradeRelay가 탭별 같은 행 수를 구독한다). 순위와 거래대금은 REST 폴링 그대로라,
  // 다음 폴링 전까지 등락률과 순서가 잠깐 어긋날 수 있다. 1주일 이상 기간의 등락률은 기간 시작
  // 대비라 오늘 기준 푸시로 덮으면 안 된다.
  const liveRankingCodes =
    isRealMode && !isLongPeriod ? (rankingQuery.data ?? []).slice(0, LIVE_TOP_ROWS).map((row) => row.stockCode) : []
  const rankingSocketPrices = useStockPriceSocket(liveRankingCodes)

  // 1주 변화는 서버가 이미 변화량 순으로 정렬해 내려주므로 다시 정렬하지 않는다. 종합 순위는 compositePercentile 순이다
  // (절대점수는 40~60 구간에 쏠려 변별력이 없었다, 2026-09 감사 세션).
  const scoreRows: ScoreRow[] = (
    scoreSort === 'week'
      ? [...(scoreQuery.data ?? [])]
      : [...(scoreQuery.data ?? [])].sort(
          (a, b) => (b.compositePercentile ?? -Infinity) - (a.compositePercentile ?? -Infinity),
        )
  ).map((item, index) => {
    const socketPrice = scoreSocketPrices[item.stockCode]
    const livePrice = isLivePriceFresh(socketPrice) ? socketPrice : (scoreRestPrices[item.stockCode] ?? socketPrice)
    return {
      rank: index + 1,
      stockCode: item.stockCode,
      stockName: item.stockName,
      logoUrl: item.logoUrl ?? buildStockLogoUrl(item.stockCode),
      overseas: item.overseas,
      trendScore: item.trendScore,
      meanReversionScore: item.meanReversionScore,
      compositeScore: item.compositeScore,
      compositePercentile: item.compositePercentile,
      shortHistoryDays: item.shortHistoryDays,
      scoreChange: item.scoreChange,
      price: livePrice?.currentPrice ?? null,
      changeRate: livePrice?.changeRate ?? null,
      tradingAmount: item.avgTradingValue,
    }
  })
  const scoreEmptyText = quadrantFilter
    ? `${effectiveWatchlistOnly ? '관심종목' : '전 종목'} 중 이 상태인 종목이 없습니다.`
    : effectiveWatchlistOnly
      ? '관심 종목이 없거나 아직 계산된 스코어가 없습니다.'
      : '아직 계산된 스코어가 없습니다.'
  // 불러오지 못한 것을 "계산된 스코어가 없다"고 말하지 않도록 실패는 따로 알린다.
  const scoreEmptyMessage = scoreQuery.isError ? (
    <div role="alert">
      <p>스코어를 불러오지 못했습니다.</p>
      <button
        type="button"
        onClick={() => {
          void scoreQuery.refetch()
          onRetry()
        }}
        className="mt-3 rounded-lg bg-selected px-3.5 py-2 text-sm font-semibold text-gray-900"
      >
        다시 시도
      </button>
    </div>
  ) : (
    scoreEmptyText
  )

  const displayRows: DisplayRow[] = isRealMode
    ? (rankingQuery.data ?? []).map((row) => {
        const livePrice = !isLongPeriod ? rankingSocketPrices[row.stockCode] : undefined
        const isLive = isLivePriceFresh(livePrice)
        return {
          stockCode: row.stockCode,
          stockName: row.stockName,
          logoUrl: row.logoUrl ?? buildStockLogoUrl(row.stockCode),
          overseas: row.currency === 'USD',
          currency: row.currency,
          tradingAmount: row.tradingAmount,
          price: isLive ? (livePrice?.currentPrice ?? row.currentPrice) : row.currentPrice,
          changeRate: isLive ? (livePrice?.changeRate ?? row.changeRate) : row.changeRate,
          detailAvailable: row.detailAvailable,
          // 2026-09-24 - 급상승/급하락/거래대금 탭도 백엔드가 스코어를
          // 조인해 내려주므로 그대로 표시한다(값이 없으면 null - RankingRow가 "-"로 처리).
          compositeScore: row.compositeScore,
        }
      })
    : []

  const isLoading =
    isRoleLoading ||
    (isRealMode && rankingQuery.isLoading) ||
    (isScoreMode && (isResolving || (isPremium && scoreQuery.isLoading)))
  const rowCount = isScoreMode ? scoreRows.length : displayRows.length
  // 스코어 탭이면서 구독 여부 확인이 끝났는데 구독자가 아닌 경우에만
  // 잠금 스켈레톤을 보여준다 - isResolving 동안은 위 isLoading이 이미
  // "불러오는 중..." 행을 보여주므로 잠금 UI가 번쩍이지 않는다.
  const showScoreGate = isScoreMode && !isRoleLoading && !isResolving && !isPremium

  // 스코어/급상승/급하락/거래대금 전부에 "관심종목만 보기" 하트 토글을 공통으로 둔다(2026-07-18~20 피드백).
  // 종목별 하트와 같은 색상 패턴(빨강=on)이다. 스코어는 정렬 옆, 시세 정렬(ADMIN)은 기간 선택 옆에 놓는다.
  const watchToggle = showWatchlistOnlyToggle && (
    <button
      type="button"
      onClick={() => setWatchlistOnly(!watchlistOnly)}
      aria-pressed={watchlistOnly}
      className={`flex h-9 items-center gap-1.5 whitespace-nowrap rounded-lg px-2.5 text-sm transition ${
        watchlistOnly ? 'bg-selected font-semibold text-gray-900' : 'font-medium text-gray-600 hover:bg-selected'
      }`}
    >
      <svg
        aria-hidden="true"
        width="16"
        height="16"
        viewBox="0 0 24 24"
        className={watchlistOnly ? 'fill-red-600 stroke-red-600' : 'fill-none stroke-gray-500'}
        strokeWidth="1.6"
      >
        <path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 1 0-7.8 7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8Z" />
      </svg>
      관심종목만
    </button>
  )

  const heading = quadrantFilter
    ? effectiveWatchlistOnly
      ? `관심종목 중 ${quadrantFilter}`
      : `${quadrantFilter}${quadrantCount != null ? ` ${quadrantCount.toLocaleString('ko-KR')}종목` : ''}`
    : effectiveWatchlistOnly
      ? '관심종목 순위'
      : '전체 순위'

  return (
    <section aria-label="종목 순위" className="@container">
      {showPrices && (
        <div className="mb-2 flex flex-wrap items-center gap-2">
          <SegmentTabs label="정렬 기준" options={SORT_OPTIONS} value={sortKey} onChange={onSortKeyChange} />
          {isRealMode && (
            <div className="relative flex items-center">
              <select
                aria-label="기간"
                value={period}
                onChange={(event) => setPeriod(event.target.value as Period)}
                className="appearance-none rounded-lg border border-gray-300 bg-white py-1.5 pl-2.5 pr-7 text-sm font-medium text-gray-600 transition outline-none focus:border-gray-500"
              >
                {PERIOD_OPTIONS.map((option) => (
                  <option key={option} value={option}>
                    {option}
                  </option>
                ))}
              </select>
              <svg
                className="pointer-events-none absolute right-2 top-1/2 -translate-y-1/2 stroke-gray-500"
                width="10"
                height="10"
                viewBox="0 0 24 24"
                fill="none"
                strokeWidth="2.5"
              >
                <path d="m6 9 6 6 6-6" />
              </svg>
            </div>
          )}
          {isRealMode && watchToggle}
        </div>
      )}

      {isScoreMode && (
        <div className="mb-3 flex min-h-9 flex-wrap items-center justify-between gap-x-3 gap-y-1">
          <div className="flex items-baseline gap-2.5">
            <h2 className="text-[17px] font-bold tracking-tight text-gray-900">{heading}</h2>
            {quadrantFilter && (
              <button
                type="button"
                onClick={onClearQuadrant}
                className="whitespace-nowrap text-[13px] font-medium text-gray-600 underline underline-offset-4 hover:text-gray-900"
              >
                전체 보기
              </button>
            )}
          </div>
          {/* 잠금 화면에서는 정렬할 값이 없어 숨긴다. */}
          {!showScoreGate && (
            <div className="flex items-center gap-1">
              {watchToggle}
              <SegmentTabs label="스코어 정렬" options={SCORE_SORT_OPTIONS} value={scoreSort} onChange={setScoreSort} />
            </div>
          )}
        </div>
      )}

      {isScoreMode && !showScoreGate && scoreSort === 'week' && (
        <p className="mb-2 break-keep text-[13px] text-gray-600">
          1주일 전보다 종합점수가 많이 오른 순입니다. 이력이 없는 신규 종목은 제외됩니다.
        </p>
      )}
      {isRealMode && (
        <p className="mb-2 break-keep text-[13px] text-gray-600">
          {effectiveWatchlistOnly &&
            isLongPeriod &&
            sortKey !== 'amount' &&
            '기간별 관심종목 랭킹은 해당 기간 상위 100위 이내 종목만 보여드립니다. '}
          {sortKey !== 'amount' &&
            (effectiveWatchlistOnly
              ? '관심종목만 실제 등락률로 정렬했습니다. 장중에만 갱신됩니다.'
              : '실제 등락률로 정렬한 전 종목 랭킹입니다. 장중에만 갱신됩니다.')}
          {sortKey === 'amount' &&
            (effectiveWatchlistOnly
              ? '관심종목만 거래대금 기준으로 정렬했습니다(상위 100위 이내). 장중에만 갱신됩니다.'
              : '실제 거래대금으로 정렬한 랭킹입니다(상위 100위). 장중에만 갱신됩니다.')}
        </p>
      )}

      {showScoreGate ? (
        <PremiumGate>
          <ScoreRankingSkeletonTable showPrices={showPrices} />
        </PremiumGate>
      ) : isScoreMode ? (
        <ScoreRankingTable
          rows={scoreRows}
          isLoading={isLoading}
          emptyMessage={scoreEmptyMessage}
          showPrices={showPrices}
          showChange={scoreSort === 'week'}
          showState={!quadrantFilter}
          watchlistCodes={watchlistCodes}
          onToggleWatch={onToggleWatch}
          onHighlight={onHighlight}
        />
      ) : (
        <table className="w-full text-left">
          <thead>
            <tr className={HEAD_ROW}>
              <th className="w-7">
                <span className="sr-only">순위</span>
              </th>
              <th>종목</th>
              {showPrices && <th className="text-right">현재가</th>}
              {showPrices && <th className={`text-right ${WIDE_ONLY}`}>등락률</th>}
              {showPrices && <th className="text-right">거래대금</th>}
              <th className={`w-20 text-right ${WIDE_ONLY}`}>종합점수</th>
              <th className="w-11">
                <span className="sr-only">관심종목</span>
              </th>
            </tr>
          </thead>
          <tbody>
            {(isLoading || displayRows.length === 0) && (
              <tr>
                <td colSpan={7} className="py-10 text-center text-sm text-gray-600">
                  {isLoading
                    ? '불러오는 중...'
                    : effectiveWatchlistOnly
                      ? '관심 종목이 없거나, 관심종목 중 지금 데이터가 있는 종목이 없습니다.'
                      : scope === 'overseas'
                        ? '미국장이 열려 있지 않거나 아직 데이터가 준비되지 않았습니다.'
                        : '장이 열려 있지 않거나 아직 데이터가 준비되지 않았습니다.'}
                </td>
              </tr>
            )}
            {displayRows.map((row, index) => (
              <RankingRow
                key={row.stockCode}
                row={row}
                index={index}
                showPrices={showPrices}
                isWatched={watchlistCodes.has(row.stockCode)}
                onToggleWatch={onToggleWatch}
                onHighlight={onHighlight}
              />
            ))}
          </tbody>
        </table>
      )}
      {!showScoreGate && isScoreMode && rowCount > 0 && scoreQuery.hasNextPage && (
        <div className="mt-4 text-center text-[13px] text-gray-600">
          <p role="status">
            {scoreQuery.isFetchNextPageError
              ? '더 불러오지 못했습니다.'
              : `${rowCount.toLocaleString('ko-KR')}위까지 보고 있습니다.`}
          </p>
          <button
            type="button"
            onClick={() => void scoreQuery.fetchNextPage()}
            disabled={scoreQuery.isFetchingNextPage}
            className="mt-2 rounded-lg bg-selected px-4 py-2.5 text-sm font-semibold text-gray-900"
          >
            {scoreQuery.isFetchingNextPage
              ? '불러오는 중...'
              : scoreQuery.isFetchNextPageError
                ? '다시 시도'
                : '더 보기'}
          </button>
        </div>
      )}
      {isRealMode && !isLoading && rowCount >= MAX_ROWS && (
        <p className="mt-3 text-center text-[13px] text-gray-600">상위 {MAX_ROWS}종목까지 보여드립니다.</p>
      )}
    </section>
  )
}
