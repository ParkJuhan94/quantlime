import type { ReactNode } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useFlashOnChange } from '../../hooks/useFlashOnChange'
import { changeRateColorClass, formatChangeRate, formatPrice, formatTradingAmount } from '../../utils/priceFormat'
import { quadrantOf } from '../../utils/quadrantStyle'
import { formatScore, formatTopPercent } from '../../utils/scoreFormat'
import { InfoPopover } from '../common/InfoPopover'
import { StockLogo } from '../common/StockLogo'
import { QuadrantGlyph } from '../score/QuadrantGlyph'
import { openStockDetail } from './openStockDetail'
import { BODY_ROW, HEAD_ROW } from './rankingStyles'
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
  // 한 상태만 골라 보는 중이면 행마다 같은 상태 이름을 되풀이하지 않는다.
  showState: boolean
}

// 화면 폭이 아니라 목록 폭 기준이다 - 지도 옆에 놓일 때와 아래로 내려갈 때, 사이드패널을 펼칠 때 모두 맞춰진다.
// 상태 이름 열이 없는 폭에서는 종목 앞의 상태 기호가 대신한다.
const stateColumn = (showPrices: boolean) =>
  showPrices ? 'hidden @min-[760px]:table-cell' : 'hidden @min-[600px]:table-cell'
const stateGlyph = (showPrices: boolean) => (showPrices ? '@min-[760px]:hidden' : '@min-[600px]:hidden')
const PRICE_COLUMN = 'hidden @min-[600px]:table-cell'
// 휴대폰의 1주 변화 정렬은 점수 변화만 남기고 두 점수를 접는다.
const scoreColumn = (showChange: boolean) => (showChange ? 'hidden @min-[440px]:table-cell' : '')
const RANK_COLUMN = 'hidden @min-[440px]:table-cell'
const AMOUNT_COLUMN = 'hidden @min-[860px]:table-cell'

const TREND_GUIDE = '오르는 흐름이 얼마나 뚜렷한지 봅니다. 높을수록 상승추세입니다.'
const REVERSION_GUIDE = '평소보다 얼마나 눌렸는지 봅니다. 높을수록 많이 눌렸고, 낮을수록 과열입니다.'

const NUMBER = 'whitespace-nowrap text-right text-[15px] font-medium tabular-nums text-gray-900'

function TableHead({ showPrices, showChange, showState }: ColumnOptions) {
  return (
    <thead>
      <tr className={HEAD_ROW}>
        <th className="w-7">
          <span className="sr-only">순위</span>
        </th>
        <th>종목</th>
        {showState && <th className={stateColumn(showPrices)}>상태</th>}
        <th className={`w-[76px] text-right @min-[560px]:w-[84px] ${scoreColumn(showChange)}`}>
          추세추종
          <InfoPopover label="추세추종">{TREND_GUIDE}</InfoPopover>
        </th>
        <th className={`w-[76px] text-right @min-[560px]:w-[84px] ${scoreColumn(showChange)}`}>
          평균회귀
          <InfoPopover label="평균회귀">{REVERSION_GUIDE}</InfoPopover>
        </th>
        {showPrices && <th className={`w-[104px] text-right ${PRICE_COLUMN}`}>현재가</th>}
        {showPrices && <th className={`w-[104px] text-right ${AMOUNT_COLUMN}`}>거래대금</th>}
        {showChange ? (
          <th className="w-[84px] text-right">
            점수 변화
            <InfoPopover label="점수 변화">
              종합점수가 1주일 전보다 얼마나 달라졌는지입니다. 종합점수는 두 점수의 평균입니다.
            </InfoPopover>
          </th>
        ) : (
          <th className={`w-[96px] text-right ${RANK_COLUMN}`}>
            종합 순위
            <InfoPopover label="종합 순위">
              두 점수가 같은 시장에서 각각 몇 등인지 구해 평균 낸 순위입니다. 한쪽 점수만 아주 높은 종목이 위를 차지하지
              않게 하려는 것입니다.
            </InfoPopover>
          </th>
        )}
        <th className="w-11">
          <span className="sr-only">관심종목</span>
        </th>
      </tr>
    </thead>
  )
}

function Row({
  row,
  showPrices,
  showChange,
  showState,
  isWatched,
  onToggleWatch,
  onHighlight,
}: ColumnOptions & {
  row: ScoreRow
  isWatched: boolean
  onHighlight: (stockCode: string | null) => void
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
      onMouseEnter={() => onHighlight(row.stockCode)}
      onMouseLeave={() => onHighlight(null)}
      onFocus={() => onHighlight(row.stockCode)}
      onBlur={() => onHighlight(null)}
      className={`cursor-pointer ${BODY_ROW}`}
    >
      <td className="pr-2 text-sm tabular-nums text-gray-600">{row.rank}</td>
      <td className="pr-3">
        <div className="flex items-center gap-2.5">
          {showState && (
            <span className={`flex shrink-0 ${stateGlyph(showPrices)}`}>
              <QuadrantGlyph quadrant={quadrant} />
              <span className="sr-only">{quadrant}</span>
            </span>
          )}
          {/* 좁은 화면은 종목명이 잘리지 않는 것이 먼저라 로고를 뺀다. */}
          <span className="hidden shrink-0 @min-[500px]:flex">
            <StockLogo
              logoUrl={row.logoUrl}
              stockName={row.stockName}
              overseas={row.overseas}
              className="h-[26px] w-[26px]"
            />
          </span>
          <div className="min-w-0">
            <p className="break-keep wrap-anywhere text-[15px] font-semibold leading-snug text-gray-900">
              <Link to={`/stocks/${row.stockCode}`} onClick={(event) => event.stopPropagation()}>
                {row.stockName}
              </Link>
              {row.shortHistoryDays != null && ' '}
              {row.shortHistoryDays != null && (
                <span className="whitespace-nowrap text-xs font-medium text-gray-600">
                  시세 {row.shortHistoryDays}일치
                  {/* 행 전체가 종목으로 이동하는 버튼이라, 설명을 누를 때는 이동하지 않게 막는다. */}
                  <span onClick={(event) => event.stopPropagation()}>
                    <InfoPopover label="시세 이력">
                      시세 이력이 60거래일보다 짧은 종목입니다. 점수가 0점이나 100점으로 쉽게 치우칩니다.
                    </InfoPopover>
                  </span>
                </span>
              )}
            </p>
            {showPrices && (
              <p className="text-xs tabular-nums text-gray-900 @min-[600px]:hidden">
                {formatPrice(row.price, currency)}{' '}
                <span className={changeRateColorClass(row.changeRate)}>{formatChangeRate(row.changeRate)}</span>
              </p>
            )}
          </div>
        </div>
      </td>
      {showState && (
        <td className={`pr-2 ${stateColumn(showPrices)}`}>
          <span className="flex items-center gap-2 whitespace-nowrap text-[13px] text-gray-900">
            <QuadrantGlyph quadrant={quadrant} />
            {quadrant ?? '-'}
          </span>
        </td>
      )}
      <td className={`${NUMBER} ${scoreColumn(showChange)}`}>
        {row.trendScore == null ? '-' : Math.round(row.trendScore)}
      </td>
      <td className={`${NUMBER} ${scoreColumn(showChange)}`}>
        {row.meanReversionScore == null ? '-' : Math.round(row.meanReversionScore)}
      </td>
      {showPrices && (
        <td className={`whitespace-nowrap text-right tabular-nums ${PRICE_COLUMN}`}>
          <p className="text-sm font-medium leading-tight text-gray-900">{formatPrice(row.price, currency)}</p>
          <p className="text-xs">
            <span
              className={`rounded transition-colors duration-[1500ms] ${changeRateColorClass(row.changeRate)} ${flashClass}`}
            >
              {formatChangeRate(row.changeRate)}
            </span>
          </p>
        </td>
      )}
      {showPrices && (
        <td className={`whitespace-nowrap text-right text-sm tabular-nums text-gray-900 ${AMOUNT_COLUMN}`}>
          {row.tradingAmount != null ? formatTradingAmount(row.tradingAmount, currency) : '-'}
        </td>
      )}
      {showChange ? (
        <td className="whitespace-nowrap text-right tabular-nums">
          <p
            className={`text-[15px] font-semibold leading-tight ${
              (row.scoreChange ?? 0) >= 0 ? 'text-red-700' : 'text-blue-700'
            }`}
          >
            {row.scoreChange != null && row.scoreChange >= 0 ? '+' : ''}
            {formatScore(row.scoreChange)}
          </p>
          <p className="text-xs text-gray-600">종합 {formatScore(row.compositeScore)}</p>
        </td>
      ) : (
        <td className={`${NUMBER} ${RANK_COLUMN}`}>{formatTopPercent(row.compositePercentile)}</td>
      )}
      <td>
        <WatchButton stockCode={row.stockCode} isWatched={isWatched} onToggleWatch={onToggleWatch} />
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
  showState,
  watchlistCodes,
  onToggleWatch,
  onHighlight,
}: ColumnOptions & {
  rows: ScoreRow[]
  isLoading: boolean
  emptyMessage: ReactNode
  watchlistCodes: Set<string>
  onToggleWatch: (stockCode: string) => void
  onHighlight: (stockCode: string | null) => void
}) {
  const columns = { showPrices, showChange, showState }
  return (
    <table className="w-full text-left">
      <TableHead {...columns} />
      <tbody>
        {(isLoading || rows.length === 0) && (
          <tr>
            {/* 좁은 화면에서 숨는 열이 있어 colSpan은 넉넉히 잡는다(남는 값은 무시된다). */}
            <td colSpan={10} className="py-10 text-center text-sm text-gray-600">
              {isLoading ? '불러오는 중...' : emptyMessage}
            </td>
          </tr>
        )}
        {!isLoading &&
          rows.map((row) => (
            <Row
              key={row.stockCode}
              row={row}
              {...columns}
              isWatched={watchlistCodes.has(row.stockCode)}
              onToggleWatch={onToggleWatch}
              onHighlight={onHighlight}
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
      <TableHead showPrices={showPrices} showChange={false} showState />
      <tbody>
        {Array.from({ length: 12 }).map((_, i) => (
          // oxlint-disable-next-line react/no-array-index-key -- 고정 개수 로딩 스켈레톤
          <tr key={i} className="border-b border-line [&>td]:h-[47px]">
            <td className="text-sm text-gray-600">{i + 1}</td>
            <td>
              <span className="flex items-center gap-2.5">
                <span className="h-[26px] w-[26px] shrink-0 rounded-full bg-line" />
                <span className="h-3 w-20 rounded bg-line" />
              </span>
            </td>
            <td className={stateColumn(showPrices)}>
              <span className="block h-3 w-24 rounded bg-line" />
            </td>
            <td>
              <span className="ml-auto block h-3 w-7 rounded bg-line" />
            </td>
            <td>
              <span className="ml-auto block h-3 w-7 rounded bg-line" />
            </td>
            {showPrices && <td className={PRICE_COLUMN} />}
            {showPrices && <td className={AMOUNT_COLUMN} />}
            <td className={RANK_COLUMN}>
              <span className="ml-auto block h-3 w-14 rounded bg-line" />
            </td>
            <td />
          </tr>
        ))}
      </tbody>
    </table>
  )
}
