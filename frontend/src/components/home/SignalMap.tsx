import { useAuth } from '../../auth/useAuth'
import type { ScoreMapResponse } from '../../types/score'
import { formatScoreDate } from '../../utils/scoreFormat'
import { SignalMapPlot } from './SignalMapPlot'

interface SignalMapProps {
  scoreMap: ScoreMapResponse | undefined
  selectedQuadrant: string | null
  onSelectQuadrant: (quadrant: string) => void
  // 목록에서 가리키고 있는 종목. 지도에서 어디 있는지 표시한다.
  highlightedCode: string | null
  watchlistCodes: Set<string>
}

/** 전 종목을 두 점수 위에 찍은 지도. 네 구역이 옆 목록의 필터를 겸한다. */
export function SignalMap({
  scoreMap,
  selectedQuadrant,
  onSelectQuadrant,
  highlightedCode,
  watchlistCodes,
}: SignalMapProps) {
  const { isAuthenticated } = useAuth()
  const quadrants = scoreMap?.quadrants ?? []
  const hasMarkers = quadrants.some(({ points }) => points.some(([code]) => watchlistCodes.has(code)))
  const captions = [
    scoreMap?.previousScoreDate &&
      `증감은 전 거래일(${formatScoreDate(scoreMap.previousScoreDate)})과 비교한 값입니다.`,
    hasMarkers && '테두리가 있는 점은 내 관심종목입니다.',
    !isAuthenticated && '로그인하면 내 관심종목이 지도에 표시됩니다.',
  ].filter(Boolean)

  return (
    <section aria-label="신호 지도" aria-busy={!scoreMap} className="@container">
      <SignalMapPlot
        quadrants={quadrants}
        selectedQuadrant={selectedQuadrant}
        onSelectQuadrant={onSelectQuadrant}
        highlightedCode={highlightedCode}
        watchlistCodes={watchlistCodes}
      />
      <p className="mt-4 min-h-4 break-keep px-3 text-xs text-gray-600 @min-[460px]:px-4">{captions.join(' ')}</p>
    </section>
  )
}
