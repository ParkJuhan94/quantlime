import { lazy, Suspense, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import {
  useStockChartQuery,
  useStockMinuteChartQuery,
  useStockDetailQuery,
  useStockFundamentalsQuery,
  useStockPriceQuery,
  useStockScoreHistoryQuery,
  useStockScoreQuery,
} from '../hooks/queries/useStockDetail'
import { useStockPriceSocket } from '../hooks/useStockPriceSocket'
import { useAuth } from '../auth/useAuth'
import { useIsAdmin } from '../hooks/useIsAdmin'
import { useDocumentTitle } from '../hooks/useDocumentTitle'
import { useSectionOpen } from '../hooks/useSectionOpen'
import { useRemoveWatchlist, useWatchlistQuery } from '../hooks/queries/useWatchlist'
import { useWatchlistGroupsQuery } from '../hooks/queries/useWatchlistGroups'
import { CollapsibleSection } from '../components/common/CollapsibleSection'
import { LoadingSpinner } from '../components/common/LoadingSpinner'
import { ErrorState } from '../components/common/ErrorState'
import { EmptyState } from '../components/common/EmptyState'
import { ChartIntervalSelector, type ChartIntervalOrMinute } from '../components/chart/ChartIntervalSelector'
import { MinuteCandleChart } from '../components/chart/MinuteCandleChart'
import { IndicatorControls } from '../components/chart/IndicatorControls'
import { StockFlowScoreCard } from '../components/stock/StockFlowScoreCard'
import { StockInvestorTradingSection } from '../components/stock/StockInvestorTradingSection'
import { OverlayIndicatorLegend, SubPanelIndicatorLegend } from '../components/chart/IndicatorLegend'
import type { CandleChartHandle } from '../components/chart/CandleChart'
import { QuadrantTrail } from '../components/score/QuadrantTrail'
import { ScoreHistoryChart } from '../components/score/ScoreHistoryChart'
import { ScoreSummaryRow } from '../components/score/ScoreSummaryRow'
import { BacktestSummaryCard } from '../components/stock/BacktestSummaryCard'
import { StockContentCard } from '../components/stock/StockContentCard'
import { FundamentalsRow } from '../components/stock/FundamentalsRow'
import { StockLogo } from '../components/common/StockLogo'
import { AddToWatchlistGroupPicker } from '../components/home/AddToWatchlistGroupPicker'
import { WatchButton } from '../components/home/WatchButton'
import { PremiumGate } from '../components/common/PremiumGate'
import { useIsPremium } from '../hooks/queries/useSubscription'
import { getErrorMessage, isNotFoundStatus } from '../api/errors'
import { changeRateColorClass, currencyForMarketType, formatChangeRate, formatPrice } from '../utils/priceFormat'
import type { IndicatorSettings } from '../utils/indicators'
import {
  aggregateCandles,
  aggregateMinuteCandles,
  isMinuteInterval,
  mergeDailyPages,
  minuteUnitOf,
  normalizeMinuteCandles,
  type ChartInterval,
} from '../utils/candleAggregation'
import { pricePrecisionFor } from '../utils/chartFormat'
import { SCORE_HISTORY_DAYS, describeStateDuration, recentTrail } from '../utils/scoreHistory'
import { formatSectorName } from '../utils/sectorName'
import { useFillPages } from '../hooks/useFillPages'
import { recentlyViewedStorage } from '../storage/recentlyViewedStorage'
import { indicatorSettingsStorage } from '../storage/indicatorSettingsStorage'

// lightweight-charts는 이 페이지에서만 쓰이는데도 기본적으로는 전체
// 초기 번들(관심종목/로그인 등 다른 페이지 포함)에 함께 실려 500KB+
// 청크 경고를 유발했다 - 종목 상세 진입 시에만 불러오도록 지연 로딩.
const CandleChart = lazy(() =>
  import('../components/chart/CandleChart').then((module) => ({ default: module.CandleChart })),
)

// 백엔드 PriceController의 @Max(365) 제약과 일치시킨다. 30일/90일 같은
// 기간 선택 대신 항상 한 페이지 최대치를 받아와 일봉/주봉/월봉으로만 나눠 보여주고,
// 더 과거는 차트를 왼쪽으로 밀 때 `to` 커서로 이어 받는다.
const MAX_CHART_DAYS = 365

// 주기별로 화면에 보여줄 최소 봉 수 - 첫 페이지만으로 모자라면(월봉은 12개 안팎) 이만큼 찰 때까지 자동으로
// 더 받는다. maxPages는 토스 호출 폭주를 막는 상한이고 그 이후는 사용자가 밀 때만 이어 받는다.
const MIN_BARS = { daily: 100, weekly: 80, monthly: 36, minute: 60 } as const
const MAX_AUTO_PAGES = 6
// 처음 화면에 보여줄 봉 수 - 불러온 이력이 더 길어도(예전엔 전부를 한 화면에 눌러 담았다) 최근 구간만 보이고,
// 나머지는 왼쪽으로 밀면 나온다. 일목균형표 선행스팬이나 MA120 워밍업에는 전체 이력이 계속 쓰인다.
const DISPLAY_BARS = { daily: 250, weekly: 104, monthly: 36 } as const
const MAX_AUTO_MINUTE_PAGES = 8
// 좁고 넓음은 화면이 아니라 이 영역의 폭으로 가른다 - 사이드패널을 편 작은 데스크톱도 한 줄로 쌓인다.
const SECTION = 'mt-9 border-t border-line pt-7 first:mt-0 first:border-0 first:pt-0 empty:hidden'
// 나란히 놓이면 간격으로, 쌓이면 구분선으로 나눈다.
const PAIR =
  'grid gap-x-12 gap-y-8 @min-[680px]:grid-cols-2 [&>*+*]:border-t [&>*+*]:border-line [&>*+*]:pt-7 @min-[680px]:[&>*+*]:border-t-0 @min-[680px]:[&>*+*]:pt-0'

export function StockDetailPage() {
  const { stockCode = '' } = useParams<{ stockCode: string }>()
  const [chartInterval, setChartInterval] = useState<ChartIntervalOrMinute>('daily')
  const [indicators, setIndicators] = useState<IndicatorSettings>(() => indicatorSettingsStorage.read())
  const [addTargetStockCode, setAddTargetStockCode] = useState<string | null>(null)
  const candleChartRef = useRef<CandleChartHandle>(null)

  function handleIndicatorsChange(next: IndicatorSettings) {
    setIndicators(next)
    indicatorSettingsStorage.write(next)
  }

  const detailQuery = useStockDetailQuery(stockCode)
  useDocumentTitle(detailQuery.data ? `${detailQuery.data.stockName} | 퀀트라임` : null)
  // 현재가·차트·매매동향은 관리자만 본다 - 그 외에는 요청도 보내지 않는다(useIsAdmin 참고).
  const { isAdmin } = useIsAdmin()
  // 차트는 접혀 있으면 요청도 보내지 않는다.
  const { open: chartOpen, toggle: toggleChart } = useSectionOpen('stock-chart')
  const showChart = isAdmin && chartOpen
  const priceQuery = useStockPriceQuery(stockCode, isAdmin)
  const chartQuery = useStockChartQuery(stockCode, MAX_CHART_DAYS, showChart)
  const minuteUnit = minuteUnitOf(chartInterval)
  // 분봉 모드일 땐 일봉 쿼리/집계를 쓰지 않으므로 일봉으로 고정해 둔다(타입 좁히기 겸용).
  const dailyInterval: ChartInterval = isMinuteInterval(chartInterval) ? 'daily' : chartInterval
  const isMinuteMode = minuteUnit != null
  const minuteQuery = useStockMinuteChartQuery(stockCode, showChart && isMinuteMode)
  const minuteCandles = useMemo(
    () =>
      aggregateMinuteCandles(
        normalizeMinuteCandles((minuteQuery.data?.pages ?? []).flatMap((page) => page.candles)),
        minuteUnit ?? 1,
      ),
    [minuteQuery.data, minuteUnit],
  )
  const dailyBars = useMemo(() => mergeDailyPages(chartQuery.data?.pages ?? []), [chartQuery.data])
  const chartData = useMemo(() => aggregateCandles(dailyBars, dailyInterval), [dailyBars, dailyInterval])
  // 첫 페이지만으로 봉이 모자라면(60분봉, 월봉 등) 화면에 보이기 전에 필요한 만큼 자동으로 더 받는다.
  const isFillingMinute = useFillPages(minuteQuery, minuteCandles.length, {
    minBars: MIN_BARS.minute,
    maxPages: MAX_AUTO_MINUTE_PAGES,
    enabled: showChart && isMinuteMode,
  })
  const isFillingDaily = useFillPages(chartQuery, chartData.length, {
    minBars: MIN_BARS[dailyInterval],
    maxPages: MAX_AUTO_PAGES,
    enabled: showChart && !isMinuteMode,
  })

  function loadOlderMinute() {
    if (minuteQuery.hasNextPage && !minuteQuery.isFetchingNextPage) void minuteQuery.fetchNextPage()
  }
  function loadOlderDaily() {
    if (chartQuery.hasNextPage && !chartQuery.isFetchingNextPage) void chartQuery.fetchNextPage()
  }
  const { hasPremiumAccess: isPremium, isResolving } = useIsPremium()
  const scoreQuery = useStockScoreQuery(stockCode, isPremium)
  const historyQuery = useStockScoreHistoryQuery(stockCode, SCORE_HISTORY_DAYS, isPremium)
  const historyPoints = historyQuery.data?.points ?? []
  const trail = recentTrail(historyPoints)
  const fundamentalsQuery = useStockFundamentalsQuery(stockCode)
  const livePrices = useStockPriceSocket(isAdmin ? [stockCode] : [])
  const livePrice = livePrices[stockCode]

  // 종목 상세는 비로그인도 볼 수 있는 공개 페이지라(App.tsx 라우팅
  // 참고) 하트 버튼 관련 데이터는 홈 화면과 동일하게 isAuthenticated로
  // 게이팅한다 - 관심종목 등록은 항상 그룹 지정이 필요하다("미분류" 폐지).
  const { isAuthenticated } = useAuth()
  const watchlistQuery = useWatchlistQuery(isAuthenticated)
  const groupsQuery = useWatchlistGroupsQuery(isAuthenticated)
  const removeWatchlist = useRemoveWatchlist()
  const watchlist = isAuthenticated ? (watchlistQuery.data ?? []) : []
  const watchlistGroups = isAuthenticated ? (groupsQuery.data ?? []) : []
  const isWatched = watchlist.some((item) => item.stockCode === stockCode)

  function toggleWatch() {
    if (isWatched) {
      removeWatchlist.mutate(stockCode)
    } else {
      setAddTargetStockCode(stockCode)
    }
  }

  useEffect(() => {
    if (!detailQuery.data) return
    recentlyViewedStorage.record({
      stockCode: detailQuery.data.stockCode,
      stockName: detailQuery.data.stockName,
      logoUrl: detailQuery.data.logoUrl,
      marketType: detailQuery.data.marketType,
    })
  }, [detailQuery.data])

  if (detailQuery.isLoading) {
    return <LoadingSpinner />
  }
  if (detailQuery.isError) {
    return <ErrorState message={getErrorMessage(detailQuery.error, '종목 정보를 불러오지 못했습니다.')} />
  }
  if (!detailQuery.data) {
    return null
  }

  const stock = detailQuery.data
  // 실시간 시세가 아직 도착하지 않았으면(장외 시간, 관심종목이 아니라
  // 브로드캐스트 폴링 대상이 아닌 경우 등) REST 조회값을 baseline으로 쓴다.
  const currentPrice = livePrice?.currentPrice ?? priceQuery.data?.price ?? null
  const changeRate = livePrice?.changeRate ?? priceQuery.data?.changeRate ?? null
  // 실시간 브로드캐스트(livePrice)는 통화 정보를 안 들고 있으므로
  // (PriceSnapshot 참고) REST 기준값(priceQuery)의 currency를 그대로
  // 쓴다 - 종목의 통화는 실시간/REST 어느 소스든 항상 같다.
  const currency = priceQuery.data?.currency === 'USD' ? 'USD' : 'KRW'
  const pricePrecision = pricePrecisionFor(currency)

  const hasHistory = historyPoints.length >= 2
  const score = isPremium ? scoreQuery.data : undefined

  return (
    <div className="@container">
      <div className="grid gap-x-12 gap-y-8 @min-[880px]:grid-cols-[320px_minmax(0,1fr)] @min-[1100px]:gap-x-16">
        <aside className="min-w-0">
          <div className="flex items-center gap-3.5">
            <StockLogo
              logoUrl={stock.logoUrl}
              stockName={stock.stockName}
              overseas={currencyForMarketType(stock.marketType) === 'USD'}
              className="h-12 w-12"
            />
            <div className="min-w-0">
              <div className="flex items-center">
                <h1 className="break-keep wrap-anywhere text-2xl font-bold leading-tight tracking-tight text-gray-900">
                  {stock.stockName}
                </h1>
                <span className="-my-2 -ml-3.5 shrink-0">
                  <WatchButton stockCode={stockCode} isWatched={isWatched} onToggleWatch={toggleWatch} />
                </span>
              </div>
              <p className="text-[13px] text-gray-600">
                {[stock.stockCode, [stock.marketType, formatSectorName(stock.sector)].filter(Boolean).join(' ')]
                  .filter(Boolean)
                  .join(', ')}
              </p>
            </div>
          </div>
          {isAdmin && (
            <p className="mt-3 flex items-baseline gap-2 tabular-nums">
              <span className="text-xl font-semibold text-gray-900">{formatPrice(currentPrice, currency)}</span>
              <span className={`text-sm ${changeRateColorClass(changeRate)}`}>{formatChangeRate(changeRate)}</span>
            </p>
          )}

          <div className="mt-7">
            {isResolving || scoreQuery.isLoading ? (
              <LoadingSpinner />
            ) : !isPremium ? (
              <PremiumGate>
                <ScoreSummaryRow locked />
              </PremiumGate>
            ) : score ? (
              <ScoreSummaryRow
                score={score}
                stateDuration={describeStateDuration(historyPoints)}
                showDate={!hasHistory && !historyQuery.isLoading}
              />
            ) : scoreQuery.isError && !isNotFoundStatus(scoreQuery.error) ? (
              <ErrorState message={getErrorMessage(scoreQuery.error, '스코어를 불러오지 못했습니다.')} />
            ) : (
              <EmptyState message="아직 계산된 스코어가 없습니다." />
            )}
          </div>
          {score && trail.length >= 2 && (
            <div className="mt-7">
              <QuadrantTrail trail={trail} />
            </div>
          )}
          <div className="mt-7 empty:hidden">
            <FundamentalsRow fundamentals={fundamentalsQuery.data} />
          </div>
          {/* 볼 수 있는 사람에게는 백테스트 요약이 링크를 맡는다(결과가 있을 때만). */}
          {!isResolving && !isPremium && (
            <Link
              to={`/stocks/${stockCode}/backtest`}
              className="mt-5 inline-block text-sm font-semibold text-gray-900 underline decoration-gray-300 underline-offset-4 hover:decoration-gray-900"
            >
              백테스트 보기
            </Link>
          )}
        </aside>

        <div className="@container min-w-0 border-t border-line pt-7 empty:hidden @min-[880px]:border-0 @min-[880px]:pt-0">
          {score && hasHistory && (
            <div className={SECTION}>
              <ScoreHistoryChart points={historyPoints} />
            </div>
          )}
          <div className={`${SECTION} ${PAIR}`}>
            {score && <BacktestSummaryCard stockCode={stockCode} />}
            <StockFlowScoreCard stockCode={stockCode} />
          </div>
          {score && (
            <div className={SECTION}>
              <StockContentCard stockCode={stockCode} />
            </div>
          )}
          {/* 관리자에게만 보이는 섹션은 모두에게 보이는 섹션 아래에 둔다. */}
          {isAdmin && (
            <div className="mt-9 space-y-4">
              <CollapsibleSection title="차트" open={chartOpen} onToggle={toggleChart}>
                <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                  {/* 분봉은 지표 없이 캔들+거래량만 보여준다(MinuteCandleChart 주석 참고) - 지표 UI는 숨긴다. */}
                  {isMinuteMode ? (
                    <span className="text-xs text-gray-500">
                      {minuteUnit === 60 ? '1시간봉' : `${minuteUnit}분봉`} · 최근 거래분
                    </span>
                  ) : (
                    <OverlayIndicatorLegend
                      indicators={indicators}
                      onItemClick={(key) => candleChartRef.current?.highlightSeries(key)}
                    />
                  )}
                  <div className="flex items-center gap-2">
                    {!isMinuteMode && <IndicatorControls value={indicators} onChange={handleIndicatorsChange} />}
                    <ChartIntervalSelector value={chartInterval} onChange={setChartInterval} allowMinute />
                  </div>
                </div>
                {isMinuteMode ? (
                  <>
                    {(minuteQuery.isLoading || isFillingMinute) && <LoadingSpinner />}
                    {minuteQuery.isError && (
                      <ErrorState message={getErrorMessage(minuteQuery.error, '분봉 차트를 불러오지 못했습니다.')} />
                    )}
                    {!minuteQuery.isLoading && !minuteQuery.isError && minuteCandles.length === 0 && (
                      <EmptyState message="분봉 데이터가 없습니다." />
                    )}
                    {minuteCandles.length > 0 && !isFillingMinute && (
                      <MinuteCandleChart
                        candles={minuteCandles}
                        pricePrecision={pricePrecision}
                        viewKey={`${stockCode}:${chartInterval}`}
                        onReachStart={loadOlderMinute}
                      />
                    )}
                    {minuteQuery.isFetchingNextPage && !isFillingMinute && (
                      <p className="mt-2 text-center text-xs text-gray-400">이전 분봉을 불러오는 중...</p>
                    )}
                  </>
                ) : (
                  <>
                    {(chartQuery.isLoading || isFillingDaily) && <LoadingSpinner />}
                    {chartQuery.isError && (
                      <ErrorState message={getErrorMessage(chartQuery.error, '차트를 불러오지 못했습니다.')} />
                    )}
                    {chartData.length === 0 && !chartQuery.isLoading && !chartQuery.isError && (
                      <EmptyState message="차트 데이터가 없습니다." />
                    )}
                    {chartData.length > 0 && !isFillingDaily && (
                      <Suspense fallback={<LoadingSpinner />}>
                        <CandleChart
                          ref={candleChartRef}
                          data={chartData}
                          displayDays={Math.min(chartData.length, DISPLAY_BARS[dailyInterval])}
                          indicators={indicators}
                          livePrice={chartInterval === 'daily' ? livePrice : undefined}
                          pricePrecision={pricePrecision}
                          viewKey={`${stockCode}:${chartInterval}`}
                          onReachStart={loadOlderDaily}
                        />
                      </Suspense>
                    )}
                    {chartQuery.isFetchingNextPage && !isFillingDaily && (
                      <p className="mt-2 text-center text-xs text-gray-400">이전 구간을 불러오는 중...</p>
                    )}
                    <SubPanelIndicatorLegend indicators={indicators} />
                  </>
                )}
              </CollapsibleSection>
              {/* 해외 종목은 투자자별 매매동향이 없다. */}
              {currencyForMarketType(stock.marketType) === 'KRW' && (
                <StockInvestorTradingSection stockCode={stockCode} />
              )}
            </div>
          )}
        </div>
      </div>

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
