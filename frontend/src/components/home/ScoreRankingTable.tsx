import { Link, useNavigate } from 'react-router-dom'
import { useFlashOnChange } from '../../hooks/useFlashOnChange'
import { changeRateColorClass, formatChangeRate, formatPrice, formatTradingAmount } from '../../utils/priceFormat'
import { quadrantOf } from '../../utils/quadrantStyle'
import { formatScore, formatTopPercent } from '../../utils/scoreFormat'
import { InfoPopover } from '../common/InfoPopover'
import { StockLogo } from '../common/StockLogo'
import { QuadrantSquare } from '../score/QuadrantSquare'
import { openStockDetail } from './openStockDetail'
import { WatchButton } from './WatchButton'

export interface ScoreRow {
  rank: number
  stockCode: string
  stockName: string
  logoUrl: string
  overseas: boolean
  trendScore: number | null
  meanReversionScore: number | null
  compositeScore: number | null
  compositePercentile: number | null
  // 일봉이 60거래일 미만일 때만 그 일수.
  shortHistoryDays: number | null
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

// 카드 폭이 좁으면(@2xl 미만 - 모바일, 사이드패널을 편 작은 데스크톱) 상태·점수 막대·시세 열을 숨기고
// 종목 칸에 "상태 · 추세 / 회귀"와 시세를 접어 넣는다. 화면 폭이 아니라 카드 폭 기준이라 패널 접힘에도 맞춰진다.
const WIDE_ONLY = 'hidden @2xl:table-cell'
// 거래대금은 시세까지 넣고도 폭이 남을 때만 보인다 - 좁은 폭에서 표가 옆으로 잘리지 않게 한다.
const WIDEST_ONLY = 'hidden @min-[800px]:table-cell'

const TREND_GUIDE = '오르는 흐름이 얼마나 뚜렷한지 봅니다. 높을수록 상승추세입니다.'
const REVERSION_GUIDE = '평소보다 얼마나 눌렸는지 봅니다. 높을수록 많이 눌렸고, 낮을수록 과열입니다.'

function GuideItem({ title, body }: { title: string; body: string }) {
  return (
    <p className="mt-2 first:mt-0">
      <span className="font-semibold text-gray-900">{title}</span> {body}
    </p>
  )
}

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
      <tr className="whitespace-nowrap border-b border-gray-100 text-xs font-medium text-gray-500">
        <th className="w-10 pb-2 @2xl:w-16">
          <span className="hidden @2xl:inline">순위</span>
        </th>
        <th className="pb-2">
          종목
          <span className="@2xl:hidden">
            {' '}
            · 추세추종 / 평균회귀
            <InfoPopover label="추세추종과 평균회귀">
              <GuideItem title="추세추종" body={TREND_GUIDE} />
              <GuideItem title="평균회귀" body={REVERSION_GUIDE} />
            </InfoPopover>
          </span>
        </th>
        <th className={`pb-2 ${WIDE_ONLY}`}>상태</th>
        <th className={`${showPrices ? 'w-[12%]' : 'w-[18%]'} pb-2 ${WIDE_ONLY}`}>
          추세추종
          <InfoPopover label="추세추종">{TREND_GUIDE}</InfoPopover>
        </th>
        <th className={`${showPrices ? 'w-[12%]' : 'w-[18%]'} pb-2 ${WIDE_ONLY}`}>
          평균회귀
          <InfoPopover label="평균회귀">{REVERSION_GUIDE}</InfoPopover>
        </th>
        {showPrices && <th className={`pb-2 pl-2 text-right ${WIDE_ONLY}`}>현재가</th>}
        {showChange && <th className="pb-2 pl-2 text-right">점수 변화</th>}
        <th className="pb-2 pl-2 text-right">
          {showChange ? '종합' : '종합 순위'}
          <InfoPopover label="종합 순위와 종합점수">
            <GuideItem
              title="종합 순위"
              body="두 점수가 같은 시장에서 각각 몇 등인지 구해 평균 낸 순위입니다. 한쪽 점수만 아주 높은 종목이 위를 차지하지 않게 하려는 것이라, 종합점수 순서와 다릅니다."
            />
            <GuideItem
              title="종합점수"
              body="두 점수의 평균입니다. 두 점수가 반대로 움직이면 50 근처로 모이니 상태와 함께 보세요."
            />
          </InfoPopover>
        </th>
        {showPrices && <th className={`pb-2 pl-2 text-right ${WIDEST_ONLY}`}>거래대금</th>}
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
          <span className="hidden text-xs font-semibold text-gray-500 @2xl:inline">{row.rank}</span>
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
          <div>
            <p className="text-sm font-semibold text-gray-900">
              <Link to={`/stocks/${row.stockCode}`} onClick={(event) => event.stopPropagation()}>
                {row.stockName}
              </Link>
              {row.shortHistoryDays != null && (
                <span className="ml-1.5 inline-block whitespace-nowrap rounded bg-gray-100 px-1.5 text-[11px] font-medium leading-[18px] text-gray-600">
                  이력 짧음 · {row.shortHistoryDays}일
                </span>
              )}
            </p>
            <p className="hidden text-xs text-gray-500 @2xl:block">{row.stockCode}</p>
            {quadrant && (
              <p className="text-xs tabular-nums text-gray-500 @2xl:hidden">
                {quadrant} · {Math.round(row.trendScore ?? 0)} / {Math.round(row.meanReversionScore ?? 0)}
              </p>
            )}
            {showPrices && (
              <p className="text-xs tabular-nums text-gray-900 @2xl:hidden">
                {formatPrice(row.price, currency)}{' '}
                <span className={changeRateColorClass(row.changeRate)}>{formatChangeRate(row.changeRate)}</span>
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
        <td className={`whitespace-nowrap pl-2 text-right ${WIDE_ONLY}`}>
          <p className="text-sm font-semibold text-gray-900">{formatPrice(row.price, currency)}</p>
          <p className="text-xs">
            <span
              className={`rounded transition-colors duration-[1500ms] ${changeRateColorClass(row.changeRate)} ${flashClass}`}
            >
              {formatChangeRate(row.changeRate)}
            </span>
          </p>
        </td>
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
        {/* 줄을 세운 기준을 크게 적는다 - 종합 순위 정렬에서 점수를 크게 두면 순서가 뒤섞인 것처럼 보인다. */}
        <p className="text-sm font-semibold tabular-nums text-gray-900">
          {showChange ? formatScore(row.compositeScore) : formatTopPercent(row.compositePercentile)}
        </p>
        {!showChange && <p className="text-xs tabular-nums text-gray-500">{formatScore(row.compositeScore)}점</p>}
      </td>
      {showPrices && (
        <td className={`whitespace-nowrap py-2.5 pl-2 text-right text-sm text-gray-900 ${WIDEST_ONLY}`}>
          {row.tradingAmount != null ? (
            formatTradingAmount(row.tradingAmount, currency)
          ) : (
            <span className="text-gray-300">-</span>
          )}
        </td>
      )}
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
            <td colSpan={11} className="py-6 text-center text-sm text-gray-500">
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
            {showPrices && <td className={WIDE_ONLY} />}
            <td className="py-2.5 text-right">
              <span className="ml-auto inline-block h-5 w-14 rounded-lg bg-gray-100" />
            </td>
            {showPrices && <td className={WIDEST_ONLY} />}
          </tr>
        ))}
      </tbody>
    </table>
  )
}
