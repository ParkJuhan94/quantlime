import type { CSSProperties } from 'react'
import type { ScoreResponse } from '../../types/score'
import { QUADRANT_BADGE_STYLES, QUADRANT_LINE_COLORS, QUADRANT_ORDER } from '../../utils/quadrantStyle'
import { formatScore, formatScoreDate, formatTopPercent } from '../../utils/scoreFormat'

// 종목이 네 상태(추세추종 x 평균회귀 사분면) 중 어디인지 보여준다. 예전의 매도~매수 5단계 등급은 이후 수익률과의
// 관계가 확인되지 않아 내렸다(2026-12-22). 설명은 상태를 풀어 쓴 것이고 매매 의견이 아니다.
const QUADRANT_GUIDES: Record<string, string> = {
  '상승추세 눌림목': '오르는 흐름 속에서 평소보다 눌린 상태',
  '추세 연장·과열': '오르는 흐름이 이어져 단기로 과열된 상태',
  '낙폭과대·위험': '내리는 흐름 속에서 많이 떨어진 상태',
  '하락추세 반등실패': '내리는 흐름인데 단기로는 눌리지 않은 상태',
}

type ScoreSummaryRowProps = { locked: true; score?: undefined } | { locked?: false; score: ScoreResponse }

// locked=true(비구독)면 실제 값을 아예 안 받고 회색 스켈레톤만 그린다 - 어느 상태인지도 스코어의 결론이라
// 노출하면 안 되므로 네 칸 전부 비활성 스타일로 그리고, PremiumGate가 블러+CTA로 덮는다.
export function ScoreSummaryRow(props: ScoreSummaryRowProps) {
  if (props.locked) {
    return (
      <div className="max-w-xl flex-1 rounded-2xl border border-gray-100 bg-gradient-to-br from-white to-gray-50 p-4">
        <div className="mb-1.5 flex items-center justify-between">
          <p className="text-xs font-semibold text-gray-700">현재 상태</p>
          <span className="inline-block h-3 w-20 rounded bg-gray-200" />
        </div>
        <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          {QUADRANT_ORDER.map((quadrant) => (
            <div
              key={quadrant}
              className="flex items-center justify-center rounded-xl border border-gray-200 bg-gray-50 px-2 py-4 text-center"
            >
              <span className="text-xs font-medium text-gray-400">{quadrant}</span>
            </div>
          ))}
        </div>
        <div className="mt-3 flex items-center gap-3 border-t border-gray-100 pt-3">
          <LockedStat label="종합 순위" />
          <span className="h-6 w-px bg-gray-200" />
          <LockedStat label="추세추종" />
          <span className="h-6 w-px bg-gray-200" />
          <LockedStat label="평균회귀" />
        </div>
      </div>
    )
  }

  const { score } = props
  return (
    <div className="max-w-xl flex-1 rounded-2xl border border-gray-100 bg-gradient-to-br from-white to-gray-50 p-4">
      <div className="mb-1.5 flex items-center justify-between">
        <p className="text-xs font-semibold text-gray-700">현재 상태</p>
        <p className="text-[10px] text-gray-400">{formatScoreDate(score.scoreDate)} 종가 기준</p>
      </div>

      <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
        {QUADRANT_ORDER.map((quadrant) => {
          const isActive = quadrant === score.quadrant
          return (
            <div
              key={quadrant}
              aria-current={isActive || undefined}
              style={
                isActive ? ({ '--glow-color': `${QUADRANT_LINE_COLORS[quadrant]}8c` } as CSSProperties) : undefined
              }
              className={`flex items-center justify-center rounded-xl px-2 py-4 text-center transition ${
                isActive
                  ? `${QUADRANT_BADGE_STYLES[quadrant]} animate-glow-pulse`
                  : 'border border-gray-200 bg-gray-50 text-gray-500'
              }`}
            >
              <span className={`text-xs ${isActive ? 'font-bold' : 'font-medium'}`}>{quadrant}</span>
            </div>
          )
        })}
      </div>
      <p className="mt-2 text-xs text-gray-600">
        {score.quadrant ? QUADRANT_GUIDES[score.quadrant] : '데이터가 부족해 아직 상태를 정하지 못했어요'}
      </p>
      {score.shortHistoryDays != null && (
        <p className="mt-1 break-keep text-xs font-medium text-gray-900">
          이력 짧음 · 시세 이력이 {score.shortHistoryDays}거래일뿐이라 점수가 0점이나 100점으로 쉽게 치우쳐요
        </p>
      )}

      <div className="mt-3 flex items-center gap-3 border-t border-gray-100 pt-3">
        <Stat
          label="종합 순위"
          value={formatTopPercent(score.compositePercentile)}
          note={`종합점수 ${formatScore(score.compositeScore)}`}
        />
        <span className="h-6 w-px bg-gray-200" />
        <ScoreStat label="추세추종" value={score.trendScore} percentile={score.trendPercentile} />
        <span className="h-6 w-px bg-gray-200" />
        <ScoreStat label="평균회귀" value={score.meanReversionScore} percentile={score.meanReversionPercentile} />
        <div className="group relative">
          <svg
            width="15"
            height="15"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.8"
            className="cursor-help text-gray-300 transition hover:text-gray-400"
          >
            <circle cx="12" cy="12" r="9" />
            <path d="M12 11v5.5" strokeLinecap="round" />
            <circle cx="12" cy="8" r="0.75" fill="currentColor" stroke="none" />
          </svg>
          <div className="invisible absolute left-0 top-6 z-20 w-56 rounded-xl border border-gray-100 bg-white p-3 text-xs leading-relaxed text-gray-600 opacity-0 shadow-lg transition group-hover:visible group-hover:opacity-100">
            퀀트라임의 자체 로직·백테스팅을 통해 산출한 100점 만점 기준의 점수예요. 세부 산출 방식은 외부에 공개하지
            않아요.
            <p className="mt-2">
              종합 순위는 두 점수가 같은 시장에서 각각 몇 등인지 구해 평균 낸 순위라, 종합점수 순서와 달라요.
            </p>
            {score.insufficientData && (
              <p className="mt-2 text-[11px] text-gray-400">데이터가 충분하지 않아 신뢰도가 낮아요.</p>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}

function ScoreStat({ label, value, percentile }: { label: string; value: number | null; percentile: number | null }) {
  return (
    <Stat label={label} value={formatScore(value)} note={percentile != null ? formatTopPercent(percentile) : null} />
  )
}

function Stat({ label, value, note }: { label: string; value: string; note: string | null }) {
  return (
    <div className="text-left">
      <p className="text-[10px] text-gray-400">{label}</p>
      <p className="flex flex-wrap gap-x-1 text-xs font-semibold text-gray-900">
        {value}
        {note && <span className="whitespace-nowrap font-normal text-gray-400">({note})</span>}
      </p>
    </div>
  )
}

function LockedStat({ label }: { label: string }) {
  return (
    <div className="text-left">
      <p className="text-[10px] text-gray-400">{label}</p>
      <span className="mt-0.5 inline-block h-3 w-10 rounded bg-gray-200" />
    </div>
  )
}
