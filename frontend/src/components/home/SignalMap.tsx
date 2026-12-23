import { useAuth } from '../../auth/useAuth'
import type { ScoreMapQuadrant, ScoreMapResponse } from '../../types/score'
import { formatScoreDate } from '../../utils/scoreFormat'
import { formatCountChange } from '../../utils/signalMap'
import { QuadrantGlyph } from '../score/QuadrantGlyph'
import { SignalMapPlot } from './SignalMapPlot'

// 지도 위아래에 놓이는 구역 버튼. 지도에서 그 구역이 있는 쪽과 같은 자리다.
const TOP_CORNERS = ['낙폭과대·위험', '상승추세 눌림목']
const BOTTOM_CORNERS = ['하락추세 반등실패', '추세 연장·과열']

interface SignalMapProps {
  scoreMap: ScoreMapResponse | undefined
  selectedQuadrant: string | null
  onSelectQuadrant: (quadrant: string) => void
  // 목록에서 가리키고 있는 종목. 지도에서 어디 있는지 표시한다.
  highlightedCode: string | null
  watchlistCodes: Set<string>
}

/** 전 종목을 두 점수 위에 찍은 지도. 네 모서리의 구역 버튼이 옆 목록의 필터를 겸한다. */
export function SignalMap({
  scoreMap,
  selectedQuadrant,
  onSelectQuadrant,
  highlightedCode,
  watchlistCodes,
}: SignalMapProps) {
  const { isAuthenticated } = useAuth()
  const quadrants = scoreMap?.quadrants ?? []
  const byName = new Map(quadrants.map((item) => [item.quadrant, item]))
  const hasMarkers = quadrants.some(({ points }) => points.some(([code]) => watchlistCodes.has(code)))
  const captions = [
    scoreMap?.previousScoreDate && `전 거래일은 ${formatScoreDate(scoreMap.previousScoreDate)}입니다.`,
    hasMarkers && '테두리가 있는 점은 내 관심종목입니다.',
    !isAuthenticated && '로그인하면 내 관심종목이 지도에 표시됩니다.',
  ].filter(Boolean)

  const corners = (names: string[]) => (
    <div className="grid grid-cols-2">
      {names.map((name) => (
        <Corner
          key={name}
          name={name}
          item={byName.get(name)}
          selected={selectedQuadrant === name}
          faded={selectedQuadrant != null && selectedQuadrant !== name}
          onSelect={onSelectQuadrant}
        />
      ))}
    </div>
  )

  return (
    <section aria-label="신호 지도" aria-busy={!scoreMap} className="@container">
      {corners(TOP_CORNERS)}
      <div className="my-2">
        <SignalMapPlot
          quadrants={quadrants}
          selectedQuadrant={selectedQuadrant}
          onSelectQuadrant={onSelectQuadrant}
          highlightedCode={highlightedCode}
          watchlistCodes={watchlistCodes}
        />
      </div>
      {corners(BOTTOM_CORNERS)}
      <p className="mt-2 min-h-4 break-keep px-2 text-xs text-gray-600 @min-[460px]:px-3">{captions.join(' ')}</p>
    </section>
  )
}

function Corner({
  name,
  item,
  selected,
  faded,
  onSelect,
}: {
  name: string
  item: ScoreMapQuadrant | undefined
  selected: boolean
  faded: boolean
  onSelect: (quadrant: string) => void
}) {
  const change = formatCountChange(item?.change ?? null)
  return (
    <button
      type="button"
      disabled={!item}
      onClick={() => onSelect(name)}
      aria-pressed={selected}
      className={`rounded-lg px-2 py-[7px] text-left transition @min-[460px]:px-3 @min-[460px]:py-[9px] ${
        selected ? 'bg-selected' : 'hover:bg-selected/50'
      } ${faded ? 'opacity-60 hover:opacity-100' : ''}`}
    >
      <span className="flex items-center gap-2 whitespace-nowrap text-[13px] font-semibold text-gray-900 @min-[460px]:text-sm">
        <QuadrantGlyph quadrant={name} />
        {name}
      </span>
      <span className="flex flex-wrap items-baseline gap-x-2">
        <span className="text-[22px] font-bold leading-tight tracking-tight tabular-nums text-gray-900 @min-[460px]:text-[26px]">
          {item ? item.count.toLocaleString('ko-KR') : '-'}
          <span className="sr-only">종목</span>
        </span>
        {change && (
          <span className="whitespace-nowrap text-xs tabular-nums text-gray-600 @min-[460px]:text-[13px]">
            {/* 휴대폰은 자리가 좁아 비교 기준을 지도 아래 안내에만 적는다. */}
            <span className="sr-only @min-[460px]:not-sr-only">전 거래일보다 </span>
            {change}
          </span>
        )}
      </span>
    </button>
  )
}
