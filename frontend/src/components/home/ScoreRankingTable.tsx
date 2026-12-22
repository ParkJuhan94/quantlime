import { useNavigate } from 'react-router-dom'
import { useFlashOnChange } from '../../hooks/useFlashOnChange'
import { changeRateColorClass, formatChangeRate, formatPrice, formatTradingAmount } from '../../utils/priceFormat'
import { quadrantOf } from '../../utils/quadrantStyle'
import { formatScore, formatTopPercent } from '../../utils/scoreFormat'
import { StockLogo } from '../common/StockLogo'
import { GRADE_STYLES } from '../score/GradeBadge'
import { QuadrantSquare } from '../score/QuadrantSquare'
import { openStockDetail } from './openStockDetail'
import { WatchButton } from './WatchButton'

export interface ScoreRow {
  // 상태 필터를 걸기 전 목록에서의 순위 - 필터로 행이 빠져도 번호를 다시 매기지 않는다.
  rank: number
  stockCode: string
  stockName: string
  logoUrl: string
  overseas: boolean
  trendScore: number | null
  meanReversionScore: number | null
  compositeScore: number | null
  compositePercentile: number | null
  grade: string | null
  // 1주 변화 정렬에서만 값이 있다 - 기간 시작 대비 원점수 변화량.
  scoreChange: number | null
  // 아래 셋은 ADMIN에게만 채워진다(showPrices).
  price: number | null
  changeRate: number | null
  tradingAmount: number | null
}

interface ColumnOptions {
  showPrices: boolean
  showChange: boolean
}

// 카드 폭이 좁으면(@2xl 미만 - 모바일, 사이드패널을 편 작은 데스크톱) 상태·점수 막대·상대 순위 열을 숨기고
// 종목 칸에 "상태 · 추세 / 회귀"로 접어 넣는다. 화면 폭이 아니라 카드 폭 기준이라 패널 접힘에도 맞춰진다.
const WIDE_ONLY = 'hidden @2xl:table-cell'

function ScoreBar({ value }: { value: number | null }) {
  return (
    <div className="flex items-center gap-2 pr-3 tabular-nums">
      <span className="w-6 text-right text-sm font-semibold text-gray-900">
        {value == null ? '-' : Math.round(value)}
      </span>
      <span className="h-1.5 min-w-8 flex-1 overflow-hidden rounded bg-gray-100">
        <span className="block h-full rounded bg-gray-700" style={{ width: `${value ?? 0}%` }} />
      </span>
    </div>
  )
}

function TableHead({ showPrices, showChange }: ColumnOptions) {
  return (
    <thead className="sticky top-0 z-10 bg-white">
      <tr className="whitespace-nowrap border-b border-gray-100 text-xs font-medium text-gray-400">
        <th className="w-10 pb-2 @2xl:w-16">
          <span className="hidden @2xl:inline">순위</span>
        </th>
        <th className="pb-2">종목</th>
        <th className={`pb-2 ${WIDE_ONLY}`}>상태</th>
        <th className={`w-[16%] pb-2 ${WIDE_ONLY}`}>추세추종</th>
        <th className={`w-[16%] pb-2 ${WIDE_ONLY}`}>평균회귀</th>
        {showPrices && <th className="pb-2 pl-2 text-right">현재가</th>}
        {showPrices && <th className="pb-2 pl-2 text-right">등락률</th>}
        {showChange && <th className="pb-2 pl-2 text-right">점수 변화</th>}
        <th className="pb-2 pl-2 text-right">종합</th>
        {showPrices && <th className="pb-2 pl-2 text-right">거래대금</th>}
        <th className={`pb-2 pl-3 text-right ${WIDE_ONLY}`}>상대 순위</th>
      </tr>
    </thead>
  )
}

function Row({
  row,
  showPrices,
  showChange,
  isWatched,
  onToggleWatch,
}: ColumnOptions & {
  row: ScoreRow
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
  const quadrant = quadrantOf(row.trendScore, row.meanReversionScore)
  const currency = row.overseas ? 'USD' : 'KRW'

  return (
    <tr
      onClick={(event) => openStockDetail(event, navigate, row.stockCode)}
      className="cursor-pointer border-b border-gray-50 hover:bg-gray-50"
    >
      <td className="py-2.5">
        <div className="flex items-center gap-2">
          <WatchButton stockCode={row.stockCode} isWatched={isWatched} onToggleWatch={onToggleWatch} />
          <span className="hidden text-xs font-semibold text-gray-300 @2xl:inline">{row.rank}</span>
        </div>
      </td>
      <td className="py-2.5">
        <div className="flex items-center gap-2.5">
          <span className="hidden shrink-0 @2xl:block">
            <StockLogo logoUrl={row.logoUrl} stockName={row.stockName} overseas={row.overseas} className="h-7 w-7" />
          </span>
          <span className="flex shrink-0 @2xl:hidden">
            <QuadrantSquare trendScore={row.trendScore} meanReversionScore={row.meanReversionScore} />
          </span>
          {/* 시세 열이 있는 화면(ADMIN)은 좁으면 이름을 꺾지 않고 표를 가로로 스크롤한다. */}
          <div className={showPrices ? 'whitespace-nowrap' : ''}>
            <p className="text-sm font-semibold text-gray-900">{row.stockName}</p>
            <p className="hidden text-xs text-gray-400 @2xl:block">{row.stockCode}</p>
            {quadrant && (
              <p className="text-xs tabular-nums text-gray-500 @2xl:hidden">
                {quadrant} · {Math.round(row.trendScore ?? 0)} / {Math.round(row.meanReversionScore ?? 0)}
              </p>
            )}
          </div>
        </div>
      </td>
      <td className={`py-2.5 pr-3 ${WIDE_ONLY}`}>
        <div className="flex items-center gap-2 whitespace-nowrap text-[13px] text-gray-900">
          <QuadrantSquare trendScore={row.trendScore} meanReversionScore={row.meanReversionScore} />
          {quadrant ?? '-'}
        </div>
      </td>
      <td className={`py-2.5 ${WIDE_ONLY}`}>
        <ScoreBar value={row.trendScore} />
      </td>
      <td className={`py-2.5 ${WIDE_ONLY}`}>
        <ScoreBar value={row.meanReversionScore} />
      </td>
      {showPrices && (
        <>
          <td className="py-2.5 pl-2 text-right text-sm font-semibold text-gray-900">
            {formatPrice(row.price, currency)}
          </td>
          <td className="py-2.5 pl-2 text-right">
            <span
              className={`rounded px-1.5 py-0.5 text-sm font-light transition-colors duration-[1500ms] ${changeRateColorClass(row.changeRate)} ${flashClass}`}
            >
              {formatChangeRate(row.changeRate)}
            </span>
          </td>
        </>
      )}
      {showChange && (
        <td
          className={`py-2.5 pl-2 text-right text-sm font-semibold tabular-nums ${
            (row.scoreChange ?? 0) >= 0 ? 'text-red-600' : 'text-blue-600'
          }`}
        >
          {row.scoreChange != null && row.scoreChange >= 0 ? '+' : ''}
          {formatScore(row.scoreChange)}
        </td>
      )}
      <td className="whitespace-nowrap py-2.5 pl-2 text-right">
        <span className="text-sm font-semibold tabular-nums text-gray-900">{formatScore(row.compositeScore)}</span>
        {row.grade && (
          <span
            className={`ml-1.5 inline-block rounded-lg px-1.5 py-0.5 text-[11px] font-semibold ${GRADE_STYLES[row.grade] ?? 'bg-gray-100 text-gray-800'}`}
          >
            {row.grade}
          </span>
        )}
      </td>
      {showPrices && (
        <td className="py-2.5 pl-2 text-right text-sm text-gray-900">
          {row.tradingAmount != null ? (
            formatTradingAmount(row.tradingAmount, currency)
          ) : (
            <span className="text-gray-300">-</span>
          )}
        </td>
      )}
      <td className={`whitespace-nowrap py-2.5 pl-3 text-right text-sm tabular-nums text-gray-500 ${WIDE_ONLY}`}>
        {formatTopPercent(row.compositePercentile)}
      </td>
    </tr>
  )
}

export function ScoreRankingTable({
  rows,
  isLoading,
  emptyMessage,
  showPrices,
  showChange,
  watchlistCodes,
  onToggleWatch,
}: ColumnOptions & {
  rows: ScoreRow[]
  isLoading: boolean
  emptyMessage: string
  watchlistCodes: Set<string>
  onToggleWatch: (stockCode: string) => void
}) {
  return (
    <table className="w-full text-left">
      <TableHead showPrices={showPrices} showChange={showChange} />
      <tbody>
        {(isLoading || rows.length === 0) && (
          <tr>
            {/* 좁은 화면에서 숨는 열이 있어 colSpan은 넉넉히 잡는다(남는 값은 무시된다). */}
            <td colSpan={11} className="py-6 text-center text-sm text-gray-400">
              {isLoading ? '불러오는 중...' : emptyMessage}
            </td>
          </tr>
        )}
        {!isLoading &&
          rows.map((row) => (
            <Row
              key={row.stockCode}
              row={row}
              showPrices={showPrices}
              showChange={showChange}
              isWatched={watchlistCodes.has(row.stockCode)}
              onToggleWatch={onToggleWatch}
            />
          ))}
      </tbody>
    </table>
  )
}

// 비구독 상태에서 PremiumGate 안에 넣는 스켈레톤 - 실제 종목/스코어를 전혀 안 받아온 상태라 모두 회색 막대다.
export function ScoreRankingSkeletonTable({ showPrices }: { showPrices: boolean }) {
  return (
    <table className="w-full text-left">
      <TableHead showPrices={showPrices} showChange={false} />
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
            <td className={`py-2.5 ${WIDE_ONLY}`}>
              <span className="inline-block h-3 w-24 rounded bg-gray-100" />
            </td>
            <td className={`py-2.5 pr-3 ${WIDE_ONLY}`}>
              <span className="block h-1.5 rounded bg-gray-100" />
            </td>
            <td className={`py-2.5 pr-3 ${WIDE_ONLY}`}>
              <span className="block h-1.5 rounded bg-gray-100" />
            </td>
            {showPrices && <td colSpan={2} />}
            <td className="py-2.5 text-right">
              <span className="ml-auto inline-block h-5 w-14 rounded-lg bg-gray-100" />
            </td>
            {showPrices && <td />}
            <td className={`py-2.5 text-right ${WIDE_ONLY}`}>
              <span className="ml-auto inline-block h-3 w-12 rounded bg-gray-100" />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
