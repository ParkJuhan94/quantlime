import { useEffect, useRef, useState } from 'react'
import { useAuth } from '../../auth/useAuth'
import { useScoreMapQuery } from '../../hooks/queries/useDashboardScores'
import { useIsPremium } from '../../hooks/queries/useSubscription'
import { QUADRANT_DOT_STYLES } from '../../utils/quadrantStyle'
import { formatScoreDate } from '../../utils/scoreFormat'
import { formatCountChange, signalMapTitle } from '../../utils/signalMap'
import type { Scope } from './RankingTable'
import { SignalMapPlot } from './SignalMapPlot'

// Tailwind @2xl 컨테이너 폭(42rem). 카드 안쪽 폭이 이보다 좁으면 구역 정보를 지도 안에 적는다.
const WIDE_CARD_WIDTH = 672

const QUADRANT_DESCRIPTIONS: Record<string, string> = {
  '상승추세 눌림목': '오르는 흐름 속에서 잠시 눌린 상태',
  '추세 연장·과열': '흐름은 강하지만 단기로 많이 오른 상태',
  '낙폭과대·위험': '많이 떨어졌고 흐름도 약한 상태',
  '하락추세 반등실패': '흐름이 약한데 반등도 힘이 빠진 상태',
}

interface SignalMapCardProps {
  scope: Scope
  selectedQuadrant: string | null
  onSelectQuadrant: (quadrant: string) => void
  watchlistCodes: Set<string>
}

/** 전 종목을 두 점수 위에 찍은 지도. 요청이 실패하거나 점수가 없으면 카드를 숨기고 아래 랭킹만 남긴다. */
export function SignalMapCard({ scope, selectedQuadrant, onSelectQuadrant, watchlistCodes }: SignalMapCardProps) {
  const { isAuthenticated } = useAuth()
  const { hasPremiumAccess } = useIsPremium()
  const { data, isLoading } = useScoreMapQuery(scope, hasPremiumAccess)
  const cardRef = useRef<HTMLElement>(null)
  const [compact, setCompact] = useState(false)
  const title = data ? signalMapTitle(data.quadrants) : null
  const visible = isLoading || title != null

  useEffect(() => {
    const card = cardRef.current
    if (!card) return
    const observer = new ResizeObserver(([entry]) => setCompact(entry.contentRect.width < WIDE_CARD_WIDTH))
    observer.observe(card)
    return () => observer.disconnect()
  }, [visible])

  if (!visible) return null

  const quadrants = data?.quadrants ?? []
  const hasMarkers = quadrants.some(({ points }) => points.some(([code]) => watchlistCodes.has(code)))
  const captions = [
    data?.scoreDate && `${formatScoreDate(data.scoreDate)} 종가 기준`,
    data?.previousScoreDate && `늘고 준 수는 전 거래일(${formatScoreDate(data.previousScoreDate)})과 비교한 값`,
    hasMarkers && '테두리가 있는 점은 내 관심종목',
    !isAuthenticated && '로그인하면 내 관심종목이 지도에 표시됩니다',
  ].filter(Boolean)

  return (
    <section
      ref={cardRef}
      aria-label="신호 지도"
      aria-busy={isLoading}
      className="@container rounded-2xl border border-gray-100 bg-white p-4"
    >
      <h2 className="break-keep text-base font-bold text-gray-900">{title ?? '신호 지도를 불러오는 중입니다'}</h2>
      <p className="mt-0.5 break-keep text-xs text-gray-500">
        점 하나가 종목 하나입니다. 구역을 누르면 아래 랭킹이 바뀝니다
      </p>
      <div className="mt-3 grid gap-5 @2xl:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
        <div className="min-w-0">
          {isLoading ? (
            <div className="h-[300px] animate-pulse rounded-xl bg-gray-50 @2xl:h-[340px]" />
          ) : (
            <SignalMapPlot
              quadrants={quadrants}
              compact={compact}
              selectedQuadrant={selectedQuadrant}
              onSelectQuadrant={onSelectQuadrant}
              watchlistCodes={watchlistCodes}
            />
          )}
          <div className="mt-1.5 flex justify-between gap-2 text-xs text-gray-500">
            <span>← 하락추세</span>
            <span>위는 눌림, 아래는 과열</span>
            <span>상승추세 →</span>
          </div>
        </div>
        <div className="hidden h-[340px] auto-rows-fr gap-1.5 @2xl:grid">
          {quadrants.map(({ quadrant, count, change }) => (
            <button
              key={quadrant}
              type="button"
              onClick={() => onSelectQuadrant(quadrant)}
              aria-pressed={selectedQuadrant === quadrant}
              className={`flex flex-col justify-center rounded-xl border px-3 text-left transition ${
                selectedQuadrant === quadrant ? 'border-gray-900 bg-gray-100' : 'border-gray-200 hover:bg-gray-50'
              }`}
            >
              <span className="flex w-full items-baseline justify-between gap-2">
                <span className="flex items-center gap-1.5 whitespace-nowrap text-sm font-semibold text-gray-900">
                  <span className={`h-2 w-2 rounded-full ${QUADRANT_DOT_STYLES[quadrant]}`} />
                  {quadrant}
                </span>
                <span className="whitespace-nowrap text-xs text-gray-500">
                  <span className="text-base font-bold tabular-nums text-gray-900">
                    {count.toLocaleString('ko-KR')}
                  </span>
                  <span className="sr-only">종목</span>
                  {change != null && ` ${formatCountChange(change)}`}
                </span>
              </span>
              <span className="mt-0.5 break-keep text-xs text-gray-500">{QUADRANT_DESCRIPTIONS[quadrant]}</span>
            </button>
          ))}
        </div>
      </div>
      <p className="mt-2.5 min-h-4 break-keep text-xs text-gray-500">{captions.join(' · ')}</p>
    </section>
  )
}
