import type { ScoreMapResponse } from '../../types/score'
import { formatScoreDate } from '../../utils/scoreFormat'
import { signalMapTitle } from '../../utils/signalMap'
import type { Scope } from './RankingTable'
import { SegmentTabs } from './SegmentTabs'

const SCOPE_OPTIONS: { key: Scope; label: string }[] = [
  { key: 'domestic', label: '국내' },
  { key: 'overseas', label: '해외' },
]

/** 오늘 시장이 어떤 상태인지 한 문장으로 말하는 홈 제목. 지도 자료가 없으면(잠금·실패) 화면 이름만 적는다. */
export function RankingHeader({
  scope,
  onScopeChange,
  scoreMap,
  isLoading,
}: {
  scope: Scope
  onScopeChange: (scope: Scope) => void
  scoreMap: ScoreMapResponse | undefined
  isLoading: boolean
}) {
  const scopeLabel = scope === 'domestic' ? '국내' : '해외'
  const title = scoreMap ? signalMapTitle(scopeLabel, scoreMap.quadrants) : null

  return (
    <div className="flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-balance break-keep text-[22px] font-bold leading-tight tracking-tight text-gray-900 md:text-[28px]">
          {isLoading ? (
            <span className="inline-block h-[1em] w-72 max-w-full animate-pulse rounded-lg bg-line align-middle motion-reduce:animate-none">
              <span className="sr-only">신호 지도를 불러오는 중입니다</span>
            </span>
          ) : (
            (title ?? `${scopeLabel} 종목 스코어 랭킹`)
          )}
        </h1>
        <p className="mt-1.5 break-keep text-[13px] text-gray-600">
          {title && scoreMap?.scoreDate
            ? `${formatScoreDate(scoreMap.scoreDate)} 종가 기준. 점 하나가 종목 하나입니다.`
            : '스코어는 매일 장 마감 뒤 한 번 계산합니다.'}
        </p>
      </div>
      <SegmentTabs label="시장" options={SCOPE_OPTIONS} value={scope} onChange={onScopeChange} />
    </div>
  )
}
