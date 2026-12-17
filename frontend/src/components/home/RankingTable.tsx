import { useNavigate } from 'react-router-dom'
import { useState } from 'react'
import { StockLogo } from '../common/StockLogo'
import { GRADE_STYLES } from '../score/GradeBadge'
import { changeRateColorClass, formatChangeRate, formatPrice, formatTradingAmount } from '../../utils/priceFormat'
import { isLivePriceFresh } from '../../utils/livePrice'
import { formatScore } from '../../utils/scoreFormat'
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

interface RankingTableProps {
  watchlistCodes: Set<string>
  onToggleWatch: (stockCode: string) => void
}

export type Scope = 'domestic' | 'overseas'
export type SortKey = 'score' | 'amount' | 'gainers' | 'losers'
export type Period = '실시간' | '1일' | '1주일' | '1개월' | '3개월' | '6개월' | '1년'

const SCOPE_OPTIONS: { key: Scope; label: string }[] = [
  { key: 'domestic', label: '국내' },
  { key: 'overseas', label: '해외' },
]

// 필터 이름과 컬럼은 정확히 이 순서로 통일한다(사용자 요청, 2026-07-16) -
// 어느 필터를 골라도 표는 항상 같은 컬럼(현재가/등락률/스코어/거래대금/
// 산업)을 보여주고, 필터는 정렬 기준만 바꾼다. 데이터가 아직 없는 컬럼은
// 그 필터에서만 "-"로 비워둔다(거짓 숫자를 보여주지 않는다).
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

const PERIOD_OPTIONS: Period[] = ['실시간', '1일', '1주일', '1개월', '3개월', '6개월', '1년']

interface DisplayRow {
  stockCode: string
  stockName: string
  sector: string | null
  logoUrl: string
  overseas: boolean
  price: number | null
  changeRate: number | null
  currency: 'KRW' | 'USD' | null
  tradingAmount: number | null
  // 정렬(랭킹 순서)은 compositePercentile(같은 날 국내/해외 종목 대비
  // 상대 순위, 0~100)을 쓴다 - 절대점수는 40~60 구간에 쏠려 변별력이
  // 없었다(2026-09 감사 세션). 다만 등급(grade)은 이 백분위가 아니라
  // compositeScore(절대점수) 기준으로 매겨지므로(2026-09-16 재검토 -
  // 등급을 백분위 기준으로 매기면 시장 전체가 나쁜 날에도 상위 10%가
  // 기계적으로 STRONG_BUY가 되는 문제가 있었음), 배지는 compositeScore+
  // grade로 표시하고 percentile은 그 옆에 "상위 N%"로 별도 병기한다.
  compositeScore?: number | null
  compositePercentile?: number | null
  grade?: string | null
  // 스코어 탭의 기간 정렬(1주 이상)에서만 값이 있다 - 기간 시작 대비 원점수 변화량.
  scoreChange?: number | null
  // 2026-08-01 추가 - 로컬 stock 테이블에 없는 종목(해외 랭킹 상위권이
  // 백테스트 유니버스 밖인 경우)은 상세페이지/관심종목 등록이 둘 다
  // 404가 나므로 클릭·하트를 막는다. 스코어 탭은 로컬 스코어 계산
  // 결과라 항상 로컬에 존재하므로 언제나 true.
  detailAvailable: boolean
}

function RankingRow({
  row,
  index,
  showPrices,
  isWatched,
  onToggleWatch,
}: {
  row: DisplayRow
  index: number
  showPrices: boolean
  isWatched: boolean
  onToggleWatch: (stockCode: string) => void
}) {
  const navigate = useNavigate()
  const isFlashing = useFlashOnChange(row.changeRate)
  const flashClass = isFlashing
    ? row.changeRate != null && row.changeRate > 0
      ? 'bg-red-100'
      : 'bg-blue-100'
    : 'bg-transparent'

  // cmd(맥)/ctrl(윈도) 클릭 시 새 탭으로 열게 한다 - 링크가 아니라 tr에
  // onClick으로 navigate를 붙인 구조라 브라우저가 기본으로 지원하는
  // cmd+클릭 새 탭 열기가 안 먹혀서 직접 분기했다(2026-07-17 피드백).
  //
  // detailAvailable=false(로컬 stock 테이블에 없는 해외 랭킹 종목)면
  // 진입을 막는다 - 상세페이지의 종목상세/현재가/차트 API가 전부
  // getStockByCode를 거쳐 항상 404가 나므로(2026-08-01, ST_000 반복
  // 발생을 계기로 발견).
  function handleRowClick(event: React.MouseEvent) {
    if (!row.detailAvailable) {
      return
    }
    const url = `/stocks/${row.stockCode}`
    if (event.metaKey || event.ctrlKey) {
      window.open(url, '_blank')
      return
    }
    navigate(url)
  }

  return (
    <tr
      onClick={handleRowClick}
      title={row.detailAvailable ? undefined : '상세 페이지 미지원 종목'}
      className={`border-b border-gray-50 ${row.detailAvailable ? 'cursor-pointer hover:bg-gray-50' : 'opacity-60'}`}
    >
      <td className="py-2.5">
        <div className="flex items-center gap-2">
          {/* 종목상세 하트 버튼과 동일하게 border+배경 박스 스타일로
              통일한다(2026-07-17 피드백 - 예전엔 아이콘만 덩그러니 있어
              화면마다 하트가 다르게 보였음). detailAvailable=false면
              관심종목 등록도 내부적으로 getStockByCode를 거쳐 똑같이
              404가 나므로 함께 비활성화한다. */}
          <button
            type="button"
            disabled={!row.detailAvailable}
            aria-label={isWatched ? '관심종목에서 삭제' : '관심종목에 추가'}
            onClick={(event) => {
              event.stopPropagation()
              onToggleWatch(row.stockCode)
            }}
            className={`shrink-0 rounded-lg border p-1 transition disabled:cursor-not-allowed disabled:opacity-50 ${
              isWatched ? 'border-red-200 bg-red-50 hover:bg-red-100' : 'border-gray-200 hover:bg-gray-50'
            }`}
          >
            <svg
              width="14"
              height="14"
              viewBox="0 0 24 24"
              className={isWatched ? 'fill-red-600 stroke-red-600' : 'fill-none stroke-gray-300'}
              strokeWidth="2"
            >
              <path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 1 0-7.8 7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8Z" />
            </svg>
          </button>
          <span className="text-xs font-semibold text-gray-300">{index + 1}</span>
        </div>
      </td>
      <td className="py-2.5">
        <div className="flex items-center gap-2.5">
          <StockLogo logoUrl={row.logoUrl} stockName={row.stockName} overseas={row.overseas} className="h-7 w-7" />
          <div>
            <p className="text-sm font-semibold text-gray-900">{row.stockName}</p>
            <p className="text-xs text-gray-400">{row.stockCode}</p>
          </div>
        </div>
      </td>
      {showPrices && (
        <>
          <td className="py-2.5 text-right text-sm font-semibold text-gray-900">
            {formatPrice(row.price, row.currency ?? 'KRW')}
          </td>
          <td className="py-2.5 text-right">
            <span
              className={`rounded px-1.5 py-0.5 text-sm font-light transition-colors duration-[1500ms] ${changeRateColorClass(row.changeRate)} ${flashClass}`}
            >
              {formatChangeRate(row.changeRate)}
            </span>
          </td>
        </>
      )}
      <td className="py-2.5 text-right">
        {row.compositeScore != null ? (
          <div className="flex flex-col items-end gap-0.5">
            {/* 종목상세 ScoreSummaryRow처럼 등급 색과 점수 숫자를 하나의
                배지 안에 함께 담는다 - 예전엔 등급 배지와 숫자가 따로
                떨어져 있어(배지만 색, 숫자는 항상 회색) 등급과 점수가
                시각적으로 연결되지 않아 보였다는 피드백(2026-07-17).
                배지 숫자는 등급의 기준인 compositeScore(절대점수)로
                통일한다 - percentile을 쓰면 등급 색/라벨과 숫자가
                서로 다른 척도라 어긋나 보일 수 있다(2026-09-16 재검토). */}
            <span
              className={`inline-flex w-24 items-center justify-center gap-1 rounded-lg py-1 text-xs font-semibold ${
                row.grade ? (GRADE_STYLES[row.grade] ?? 'bg-gray-100 text-gray-800') : 'bg-gray-100 text-gray-500'
              }`}
            >
              {formatScore(row.compositeScore)}
              {row.grade && <span className="font-normal opacity-80">{row.grade}</span>}
            </span>
            {row.scoreChange != null && (
              <span className={`text-[10px] font-medium ${row.scoreChange >= 0 ? 'text-red-600' : 'text-blue-600'}`}>
                {row.scoreChange >= 0 ? '+' : ''}
                {formatScore(row.scoreChange)}
              </span>
            )}
            {row.scoreChange == null && row.compositePercentile != null && (
              <span className="text-[10px] text-gray-400">상위 {formatScore(100 - row.compositePercentile)}%</span>
            )}
          </div>
        ) : (
          <span className="text-sm text-gray-300">-</span>
        )}
      </td>
      {showPrices && (
        <td className="py-2.5 text-right text-sm text-gray-900">
          {row.tradingAmount != null ? (
            formatTradingAmount(row.tradingAmount, row.currency ?? 'KRW')
          ) : (
            <span className="text-gray-300">-</span>
          )}
        </td>
      )}
      <td className="max-w-[140px] py-2.5 pl-4">
        {/* 업종명이 길면("측정, 시험, 항해, 제어 및 기타 정밀기기 제조업;
            광학기기 제외" 등) 표 전체 너비를 밀어내 레이아웃이 흔들렸다 -
            칼럼 폭을 캡(max-w-[140px])하고 말줄임 처리, 전체 이름은
            title 툴팁으로 확인 가능하게 한다(2026-07-20 피드백). */}
        {row.sector && (
          <span
            title={row.sector}
            className="inline-block max-w-full truncate rounded-lg bg-gray-100 px-2 py-1 align-bottom text-xs font-medium text-gray-600"
          >
            {row.sector}
          </span>
        )}
      </td>
    </tr>
  )
}

// 스코어 탭 비구독 상태에서 PremiumGate 안에 넣는 스켈레톤 - 실제 종목/
// 스코어를 전혀 안 받아온 상태(useDashboardScoresQuery가 enabled=false)라
// 종목명·로고까지 회색 막대로 채운다. 실제 테이블과 헤더/컬럼 폭을
// 맞춰야 블러 오버레이가 자연스러워 <table> 구조 자체는 그대로 재사용한다.
function ScoreRankingSkeletonTable({ showPrices }: { showPrices: boolean }) {
  return (
    <table className="w-full min-w-[640px] text-left">
      <thead className="sticky top-0 z-10 bg-white">
        <tr className="border-b border-gray-100 text-xs font-medium text-gray-400">
          <th className="w-14 pb-2">순위</th>
          <th className="pb-2">종목</th>
          {showPrices && <th className="pb-2 text-right">현재가</th>}
          {showPrices && <th className="pb-2 text-right">등락률</th>}
          <th className="pb-2 text-right">스코어</th>
          {showPrices && <th className="pb-2 text-right">거래대금</th>}
          <th className="pb-2 pl-4 text-left">산업</th>
        </tr>
      </thead>
      <tbody>
        {Array.from({ length: 50 }).map((_, i) => (
          // oxlint-disable-next-line react/no-array-index-key -- 고정 개수 로딩 스켈레톤
          <tr key={i} className="border-b border-gray-50">
            <td className="py-2.5 text-xs font-semibold text-gray-300">{i + 1}</td>
            <td className="py-2.5">
              <div className="flex items-center gap-2.5">
                <span className="h-7 w-7 shrink-0 rounded-full bg-gray-100" />
                <span className="inline-block h-3 w-20 rounded bg-gray-100" />
              </div>
            </td>
            {showPrices && (
              <>
                <td className="py-2.5 text-right">
                  <span className="ml-auto inline-block h-3 w-12 rounded bg-gray-100" />
                </td>
                <td className="py-2.5 text-right">
                  <span className="ml-auto inline-block h-3 w-10 rounded bg-gray-100" />
                </td>
              </>
            )}
            <td className="py-2.5 text-right">
              <span className="ml-auto inline-block h-5 w-14 rounded-lg bg-gray-100" />
            </td>
            {showPrices && (
              <td className="py-2.5 text-right">
                <span className="ml-auto inline-block h-3 w-14 rounded bg-gray-100" />
              </td>
            )}
            <td className="py-2.5 pl-4">
              <span className="inline-block h-5 w-16 rounded-lg bg-gray-100" />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

export function RankingTable({ watchlistCodes, onToggleWatch }: RankingTableProps) {
  // 마지막으로 고른 필터를 기억해뒀다가 다음 방문에도 그대로 유지한다
  // (2026-07-16, 새로고침마다 초기화되는 게 불편하다는 피드백).
  const [scope, setScopeState] = useState<Scope>(() => rankingFilterStorage.read().scope)
  const [storedSortKey, setSortKeyState] = useState<SortKey>(() => rankingFilterStorage.read().sortKey)
  const [period, setPeriodState] = useState<Period>(() => rankingFilterStorage.read().period)
  const [watchlistOnly, setWatchlistOnlyState] = useState<boolean>(() => rankingFilterStorage.read().watchlistOnly)
  const { isAuthenticated } = useAuth()
  const { hasPremiumAccess: isPremium, isResolving } = useIsPremium()
  // 시세(현재가·등락률·거래대금)와 시세 기준 정렬은 관리자만 본다 - 그 외에는 저장된 필터와 무관하게 스코어 랭킹만 보여주고
  // 시세 요청도 보내지 않는다(useIsAdmin 참고).
  const { isAdmin: showPrices, isLoading: isRoleLoading } = useIsAdmin()
  const sortKey: SortKey = showPrices ? storedSortKey : 'score'

  function setScope(next: Scope) {
    setScopeState(next)
    rankingFilterStorage.write({ scope: next, sortKey: storedSortKey, period, watchlistOnly })
  }
  function setSortKey(next: SortKey) {
    setSortKeyState(next)
    rankingFilterStorage.write({ scope, sortKey: next, period, watchlistOnly })
  }
  function setPeriod(next: Period) {
    setPeriodState(next)
    rankingFilterStorage.write({ scope, sortKey: storedSortKey, period: next, watchlistOnly })
  }
  function setWatchlistOnly(next: boolean) {
    setWatchlistOnlyState(next)
    rankingFilterStorage.write({ scope, sortKey: storedSortKey, period, watchlistOnly: next })
  }

  const isRealMode = sortKey === 'gainers' || sortKey === 'losers' || sortKey === 'amount'
  const isScoreMode = sortKey === 'score'
  const periodCode = PERIOD_CODES[period]
  // 실시간/1일은 "오늘" 기준이고, 그 이상은 기간 시작 대비 변화 기준이다.
  const isLongPeriod = periodCode !== 'realtime' && periodCode !== '1d'
  // 스코어/급상승/급하락/거래대금 4개 필터 전부 "관심종목만/전체" 토글을
  // 공통으로 둔다(2026-07-18 피드백에서 스코어·급상승·급하락까지 우선
  // 통합했고, 2026-07-19 피드백으로 거래대금도 동일하게 맞춤). 스코어
  // 탭도 scope(국내/해외)를 그대로 넘긴다 - 예전엔 scope와 무관하게
  // 항상 전체를 섞어 정렬해, 국내/해외 스코어 분포 차이 때문에 상위 N개가
  // 한쪽 시장으로만 쏠리는 버그가 있었다(2026-07-30 수정).
  const showWatchlistOnlyToggle = isAuthenticated
  const effectiveWatchlistOnly = showWatchlistOnlyToggle && watchlistOnly

  // limit=50은 두 API 모두의 서버 측 상한(@Max(50), MarketController/
  // ScoreController)과 동일하다 - 스크롤로 더 볼 수 있게 하면서(2026-09-24
  // 요청) 백엔드 변경 없이 바로 올릴 수 있는 최대치라 이 값으로 맞췄다.
  const rankingQuery = useMarketRankingQuery(
    scope,
    sortKey === 'gainers' || sortKey === 'losers' || sortKey === 'amount' ? sortKey : 'gainers',
    50,
    isRealMode,
    effectiveWatchlistOnly,
    periodCode,
  )
  // 스코어 탭이 아니거나 구독자가 아니면 요청 자체를 보내지 않는다
  // (PremiumGate 참고 - 잠겨 있을 때 network 탭에 값이 안 남아야 한다).
  const scoreQuery = useDashboardScoresQuery(
    effectiveWatchlistOnly,
    50,
    scope,
    isScoreMode && isPremium && !isRoleLoading,
    periodCode,
  )
  const scoreStockCodes =
    showPrices && isScoreMode && isPremium ? (scoreQuery.data ?? []).map((item) => item.stockCode) : []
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

  const displayRows: DisplayRow[] = isScoreMode
    ? // 기간 정렬(1주 이상)은 서버가 이미 변화량 순으로 정렬해 내려주므로 다시 정렬하지 않는다.
      (isLongPeriod
        ? [...(scoreQuery.data ?? [])]
        : [...(scoreQuery.data ?? [])].sort(
            (a, b) => (b.compositePercentile ?? -Infinity) - (a.compositePercentile ?? -Infinity),
          )
      ).map((item) => {
        const socketPrice = scoreSocketPrices[item.stockCode]
        const livePrice = isLivePriceFresh(socketPrice) ? socketPrice : (scoreRestPrices[item.stockCode] ?? socketPrice)
        return {
          stockCode: item.stockCode,
          stockName: item.stockName,
          sector: item.sector,
          logoUrl: item.logoUrl ?? buildStockLogoUrl(item.stockCode),
          overseas: item.overseas,
          price: livePrice?.currentPrice ?? null,
          changeRate: livePrice?.changeRate ?? null,
          currency: item.overseas ? 'USD' : 'KRW',
          tradingAmount: item.avgTradingValue,
          compositeScore: item.compositeScore,
          compositePercentile: item.compositePercentile,
          grade: item.grade,
          scoreChange: item.scoreChange,
          detailAvailable: true,
        }
      })
    : isRealMode
      ? (rankingQuery.data ?? []).map((row) => {
          const livePrice = !isLongPeriod ? rankingSocketPrices[row.stockCode] : undefined
          const isLive = isLivePriceFresh(livePrice)
          return {
            stockCode: row.stockCode,
            stockName: row.stockName,
            sector: row.sector,
            logoUrl: row.logoUrl ?? buildStockLogoUrl(row.stockCode),
            overseas: row.currency === 'USD',
            currency: row.currency,
            tradingAmount: row.tradingAmount,
            price: isLive ? (livePrice?.currentPrice ?? row.currentPrice) : row.currentPrice,
            changeRate: isLive ? (livePrice?.changeRate ?? row.changeRate) : row.changeRate,
            detailAvailable: row.detailAvailable,
            // 2026-09-24 - 급상승/급하락/거래대금 탭도 백엔드가 스코어를
            // 조인해 내려주므로 스코어 탭과 동일하게 그대로 표시한다(값이
            // 없으면 null - RankingRow가 이미 "-"로 처리).
            compositeScore: row.compositeScore,
            compositePercentile: row.compositePercentile,
            grade: row.grade,
          }
        })
      : []

  const isLoading =
    isRoleLoading ||
    (isRealMode && rankingQuery.isLoading) ||
    (isScoreMode && (isResolving || (isPremium && scoreQuery.isLoading)))
  // 스코어 탭이면서 구독 여부 확인이 끝났는데 구독자가 아닌 경우에만
  // 잠금 스켈레톤을 보여준다 - isResolving 동안은 위 isLoading이 이미
  // "불러오는 중..." 행을 보여주므로 잠금 UI가 번쩍이지 않는다.
  const showScoreGate = isScoreMode && !isRoleLoading && !isResolving && !isPremium

  return (
    <section className="rounded-2xl border border-gray-100 bg-white p-4">
      <h2 className="mb-3 text-base font-semibold text-gray-900">{showPrices ? '실시간 랭킹' : '스코어 랭킹'}</h2>

      {/* 필터를 전부 왼쪽에 붙여 한 흐름으로 배치한다(2026-07-30 요청 -
          예전엔 관심종목 토글·기간 드롭다운이 우측 상단, 범위·정렬 토글이
          그 아래 좌/우로 나뉘어 있어 시선이 여러 번 오갔음). 범위(scope) →
          정렬(sort) → 관심종목만 보기 → 기간 순으로, 좁은 필터에서 넓은
          필터 순으로 왼쪽부터 자연스럽게 읽히게 배치. */}
      <div className="relative mb-2.5 flex flex-wrap items-center gap-2">
        <div className="flex rounded-xl bg-gray-100 p-1">
          {SCOPE_OPTIONS.map((option) => (
            <button
              key={option.key}
              type="button"
              onClick={() => setScope(option.key)}
              className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                scope === option.key ? 'bg-white text-gray-900 shadow-sm' : 'text-gray-500'
              }`}
            >
              {option.label}
            </button>
          ))}
        </div>
        {showPrices && (
          <div className="flex rounded-xl bg-gray-100 p-1">
            {SORT_OPTIONS.map((option) => (
              <button
                key={option.key}
                type="button"
                onClick={() => setSortKey(option.key)}
                className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                  sortKey === option.key ? 'bg-white text-gray-900 shadow-sm' : 'text-gray-500'
                }`}
              >
                {option.label}
              </button>
            ))}
          </div>
        )}
        {/* 별도 "관심종목 랭킹"/"/dashboard" 페이지를 새로 만드는 대신,
            스코어/급상승/급하락/거래대금 전부에 "관심종목만 보기" 토글을
            공통으로 붙였다(2026-07-18/19 피드백). 텍스트 버튼 대신
            하트 아이콘 온오프 토글로 바꾸고(2026-07-20 피드백), 종목별
            관심종목 하트와 동일한 색상 패턴(빨강=on)을 재사용해 같은
            화면 안에서 하트 색상 규칙이 하나로 통일되게 한다. */}
        {showWatchlistOnlyToggle && (
          <button
            type="button"
            onClick={() => setWatchlistOnly(!watchlistOnly)}
            aria-pressed={watchlistOnly}
            aria-label={watchlistOnly ? '관심종목만 보기 해제' : '관심종목만 보기'}
            className={`flex h-7 w-7 items-center justify-center rounded-lg border transition ${
              watchlistOnly ? 'border-red-200 bg-red-50 hover:bg-red-100' : 'border-gray-200 hover:bg-gray-50'
            }`}
          >
            <svg
              width="14"
              height="14"
              viewBox="0 0 24 24"
              className={watchlistOnly ? 'fill-red-600 stroke-red-600' : 'fill-none stroke-gray-300'}
              strokeWidth="2"
            >
              <path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 1 0-7.8 7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8Z" />
            </svg>
          </button>
        )}
        <div className="relative flex items-center">
          <select
            value={period}
            onChange={(event) => setPeriod(event.target.value as Period)}
            className="appearance-none rounded-lg border border-gray-200 bg-white py-1.5 pl-2.5 pr-7 text-xs font-medium text-gray-600 transition outline-none hover:bg-gray-50 focus:border-gray-400"
          >
            {PERIOD_OPTIONS.map((option) => (
              <option key={option} value={option}>
                {option}
              </option>
            ))}
          </select>
          <svg
            className="pointer-events-none absolute right-2 top-1/2 -translate-y-1/2"
            width="10"
            height="10"
            viewBox="0 0 24 24"
            fill="none"
            stroke="#9ca3af"
            strokeWidth="2.5"
          >
            <path d="m6 9 6 6 6-6" />
          </svg>
        </div>
      </div>

      <p className="mb-2 text-xs text-gray-400">
        {period !== '실시간' &&
          isRealMode &&
          effectiveWatchlistOnly &&
          isLongPeriod &&
          sortKey !== 'amount' &&
          '기간별 관심종목 랭킹은 해당 기간 상위 100위 이내 종목만 보여드려요 · '}
        {isScoreMode &&
          isLongPeriod &&
          `${period} 전 대비 종합점수(원점수) 변화량이 큰 순입니다 · 이력이 없는 신규 종목은 제외됩니다 · `}
        {isScoreMode &&
          (effectiveWatchlistOnly
            ? '관심종목 중 상대 순위(백분위)가 높은 순입니다'
            : '전 상장종목 중 상대 순위(백분위)가 높은 순입니다') +
            ' · 배지 숫자는 등급 산정 기준인 원점수, "상위 N%"는 같은 날 국내/해외 종목 대비 상대 순위입니다'}
        {isRealMode &&
          sortKey !== 'amount' &&
          (effectiveWatchlistOnly
            ? '관심종목만 실제 등락률로 정렬했습니다 · 장중에만 갱신됩니다'
            : '실제 등락률로 정렬한 전종목 랭킹입니다 · 장중에만 갱신됩니다')}
        {isRealMode &&
          sortKey === 'amount' &&
          (effectiveWatchlistOnly
            ? '관심종목만 거래대금 기준으로 정렬했습니다(상위 100위 이내) · 장중에만 갱신됩니다'
            : '실제 거래대금으로 정렬한 랭킹입니다(상위 100위) · 장중에만 갱신됩니다')}
      </p>

      {showScoreGate ? (
        <PremiumGate>
          <div className="max-h-[560px] overflow-x-auto overflow-y-auto">
            <ScoreRankingSkeletonTable showPrices={showPrices} />
          </div>
        </PremiumGate>
      ) : (
        // limit이 50까지 늘어난 만큼 카드 자체가 한없이 길어지지 않도록
        // 고정 높이(약 12행) 스크롤박스로 감싼다(2026-09-24 요청) - 헤더는
        // sticky로 고정해 스크롤 중에도 컬럼이 뭔지 계속 보이게 한다.
        <div className="max-h-[560px] overflow-x-auto overflow-y-auto">
          <table className="w-full min-w-[640px] text-left">
            <thead className="sticky top-0 z-10 bg-white">
              <tr className="border-b border-gray-100 text-xs font-medium text-gray-400">
                <th className="w-14 pb-2">순위</th>
                <th className="pb-2">종목</th>
                {showPrices && <th className="pb-2 text-right">현재가</th>}
                {showPrices && <th className="pb-2 text-right">등락률</th>}
                <th className="pb-2 text-right">스코어</th>
                {showPrices && <th className="pb-2 text-right">거래대금</th>}
                <th className="pb-2 pl-4 text-left">산업</th>
              </tr>
            </thead>
            <tbody>
              {isLoading && (
                <tr>
                  <td colSpan={showPrices ? 7 : 4} className="py-6 text-center text-sm text-gray-400">
                    불러오는 중...
                  </td>
                </tr>
              )}
              {!isLoading && displayRows.length === 0 && (
                <tr>
                  <td colSpan={showPrices ? 7 : 4} className="py-6 text-center text-sm text-gray-400">
                    {isScoreMode && effectiveWatchlistOnly && '관심 종목이 없거나 아직 계산된 스코어가 없습니다.'}
                    {isScoreMode && !effectiveWatchlistOnly && '아직 계산된 스코어가 없습니다.'}
                    {isRealMode &&
                      effectiveWatchlistOnly &&
                      '관심 종목이 없거나, 관심종목 중 지금 데이터가 있는 종목이 없습니다.'}
                    {isRealMode &&
                      !effectiveWatchlistOnly &&
                      (scope === 'overseas'
                        ? '미국장이 열려 있지 않거나 아직 데이터가 준비되지 않았습니다.'
                        : '장이 열려 있지 않거나 아직 데이터가 준비되지 않았습니다.')}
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
                />
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
