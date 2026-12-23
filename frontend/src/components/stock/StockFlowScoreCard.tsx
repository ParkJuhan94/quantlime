import { PremiumGate } from '../common/PremiumGate'
import { useStockFlowScoreQuery } from '../../hooks/queries/useStockDetail'
import { useIsPremium } from '../../hooks/queries/useSubscription'
import {
  FLOW_SCORE_COLUMNS,
  FLOW_SCORE_WARNING,
  flowScorePercent,
  formatFlowScore,
  hasAnyFlowScore,
} from '../../utils/flowScore'
import { formatScoreDate } from '../../utils/scoreFormat'
import type { StockFlowScoreResponse } from '../../types/stock'

// 종목 상세의 수급 점수(구독자 전용) - 외국인·기관 순매수의 강도와 지속성을 0~100으로 보여준다.
// 매수 신호가 아니라는 경고 문구를 항상 같이 보여주고, 상승/하락 색(빨강/파랑)은 쓰지 않는다(방향 신호로 읽히지 않게).
// 접근 판정은 서버와 같은 hasPremiumAccess(공개 체험 모드 포함)다. 해외 종목·미계산(서버 204)·로딩/에러는 영역을 그리지 않는다.
export function StockFlowScoreCard({ stockCode }: { stockCode: string }) {
  const { hasPremiumAccess, isResolving } = useIsPremium()
  const { data } = useStockFlowScoreQuery(stockCode, hasPremiumAccess)

  if (isResolving) return null
  if (!hasPremiumAccess) {
    return (
      <PremiumGate>
        <ScoreBody score={null} />
      </PremiumGate>
    )
  }
  if (!data || !hasAnyFlowScore(data)) return null
  return <ScoreBody score={data} />
}

// score가 null이면 잠금 화면용 자리표시자다 - 실제 점수처럼 보이는 숫자를 만들지 않고 '-'와 빈 눈금선만 그린다.
function ScoreBody({ score }: { score: StockFlowScoreResponse | null }) {
  return (
    <section>
      <h2 className="text-[17px] font-bold leading-snug tracking-tight text-gray-900">수급 점수</h2>
      <p className="mt-1 break-keep text-[13px] leading-relaxed text-gray-600">
        {score && `${formatScoreDate(score.tradeDate)} 기준. `}
        {FLOW_SCORE_WARNING}
      </p>
      <dl className="mt-2">
        {FLOW_SCORE_COLUMNS.map((column) => {
          const value = score ? score[column.id] : null
          return (
            <div key={column.id} className="flex h-[34px] items-center gap-3.5 text-sm">
              <dt className="w-[84px] shrink-0 text-gray-900">{column.label}</dt>
              <div aria-hidden="true" className="relative h-px flex-1 bg-line">
                {value != null && (
                  <span
                    className="absolute top-1/2 h-4 w-[3px] -translate-x-1/2 -translate-y-1/2 rounded-[1px] bg-gray-900"
                    style={{ left: `${flowScorePercent(value)}%` }}
                  />
                )}
              </div>
              <dd className="w-8 text-right font-semibold tabular-nums text-gray-900">{formatFlowScore(value)}</dd>
            </div>
          )
        })}
      </dl>
    </section>
  )
}
