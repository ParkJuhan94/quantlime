import type { ReactNode } from 'react'
import type { ScoreResponse } from '../../types/score'
import { QUADRANT_GUIDES } from '../../utils/quadrantStyle'
import { InfoPopover } from '../common/InfoPopover'
import { formatScore, formatScoreDate, formatTopPercent } from '../../utils/scoreFormat'
import { QuadrantGlyph } from './QuadrantGlyph'

// 종목이 네 상태(추세추종 x 평균회귀 사분면) 중 어디인지 보여준다. 예전의 매도~매수 5단계 등급은 이후 수익률과의
// 관계가 확인되지 않아 내렸다(2026-12-22).

type ScoreSummaryRowProps =
  | { locked: true; score?: undefined }
  // showDate: 산출일을 알려 주는 점수 흐름이 없을 때만 여기에 적는다.
  | { locked?: false; score: ScoreResponse; stateDuration: string | null; showDate: boolean }

const STATE = 'flex items-center gap-3 text-[25px] font-bold leading-tight tracking-tight text-gray-900'

// locked=true(비구독)면 실제 값을 아예 안 받고 회색 스켈레톤만 그린다 - 어느 상태인지도 스코어의 결론이라
// 노출하면 안 되므로 기호도 네 칸 모두 비우고, PremiumGate가 블러+CTA로 덮는다.
export function ScoreSummaryRow(props: ScoreSummaryRowProps) {
  if (props.locked) {
    return (
      <div>
        <p className={STATE}>
          <QuadrantGlyph quadrant={null} large />
          <Placeholder className="h-6 w-36" />
        </p>
        <Placeholder className="mt-3 h-4 w-full" />
        <dl className="mt-4">
          <Stat label="종합 순위" value={<Placeholder className="h-4 w-16" />} />
          <Stat label="추세추종" value={<Placeholder className="h-4 w-10" />} />
          <Stat label="평균회귀" value={<Placeholder className="h-4 w-10" />} />
        </dl>
      </div>
    )
  }

  const { score, stateDuration, showDate } = props
  return (
    <div>
      <p className={STATE}>
        <QuadrantGlyph quadrant={score.quadrant} large />
        {score.quadrant ?? '상태 미정'}
      </p>
      <p className="mt-2 break-keep text-[15px] leading-relaxed text-gray-900">
        {score.quadrant
          ? `${QUADRANT_GUIDES[score.quadrant]}입니다.`
          : '데이터가 부족해 아직 상태를 정하지 못했습니다.'}
        {stateDuration && ` ${stateDuration}`}
      </p>
      {score.shortHistoryDays != null && (
        <p className="mt-2 break-keep text-[13px] font-medium text-gray-900">
          시세 이력이 {score.shortHistoryDays}거래일뿐이라 점수가 0점이나 100점으로 쉽게 치우칩니다.
        </p>
      )}
      {showDate && <p className="mt-2 text-[13px] text-gray-600">{formatScoreDate(score.scoreDate)} 종가 기준</p>}

      <dl className="mt-4">
        <Stat
          label="종합 순위"
          info={
            <InfoPopover label="점수">
              퀀트라임의 자체 로직·백테스팅을 통해 산출한 100점 만점 기준의 점수예요. 세부 산출 방식은 외부에 공개하지
              않아요.
              <span className="mt-2 block">
                종합 순위는 두 점수가 같은 시장에서 각각 몇 등인지 구해 평균 낸 순위라, 종합점수 순서와 달라요.
              </span>
              {score.insufficientData && (
                <span className="mt-2 block text-[11px] text-gray-500">데이터가 충분하지 않아 신뢰도가 낮아요.</span>
              )}
            </InfoPopover>
          }
          value={formatTopPercent(score.compositePercentile)}
          note={`종합점수 ${formatScore(score.compositeScore)}`}
        />
        <Stat label="추세추종" value={formatScore(score.trendScore)} note={topPercentNote(score.trendPercentile)} />
        <Stat
          label="평균회귀"
          value={formatScore(score.meanReversionScore)}
          note={topPercentNote(score.meanReversionPercentile)}
        />
      </dl>
    </div>
  )
}

function topPercentNote(percentile: number | null): string | null {
  return percentile != null ? formatTopPercent(percentile) : null
}

function Stat({
  label,
  info,
  value,
  note = null,
}: {
  label: string
  info?: ReactNode
  value: ReactNode
  note?: string | null
}) {
  return (
    <div className="flex h-11 items-center border-b border-line tabular-nums">
      <dt className="flex-1 text-sm text-gray-600">
        {label}
        {info}
      </dt>
      <dd className="text-base font-semibold text-gray-900">{value}</dd>
      <dd className="w-[92px] text-right text-[13px] text-gray-600">{note}</dd>
    </div>
  )
}

function Placeholder({ className }: { className: string }) {
  return <span className={`block rounded bg-gray-300 ${className}`} />
}
