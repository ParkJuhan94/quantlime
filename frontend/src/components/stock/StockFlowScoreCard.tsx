import { PremiumGate } from '../common/PremiumGate'
import { useStockFlowScoreQuery } from '../../hooks/queries/useStockDetail'
import { useIsPremium } from '../../hooks/queries/useSubscription'
import {
  FLOW_SCORE_COLUMNS,
  FLOW_SCORE_WARNING,
  flowScoreBarPercent,
  formatFlowScore,
  hasAnyFlowScore,
} from '../../utils/flowScore'
import { formatScoreDate } from '../../utils/scoreFormat'
import type { StockFlowScoreResponse } from '../../types/stock'

// 종목 상세 투자자별 매매동향 안의 수급 점수 카드(구독자 전용) - 외국인·기관 순매수의 강도와 지속성을 0~100으로 보여준다.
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

// score가 null이면 잠금 화면용 자리표시자다 - 실제 점수처럼 보이는 숫자를 만들지 않고 '-'와 빈 막대만 그린다.
function ScoreBody({ score }: { score: StockFlowScoreResponse | null }) {
  return (
    <div className="rounded-lg border border-gray-200 bg-gray-50 p-3">
      <div className="mb-2 flex flex-wrap items-baseline justify-between gap-2">
        <h3 className="text-xs font-semibold text-gray-900">수급 점수</h3>
        {score && <span className="text-[11px] text-gray-500">{formatScoreDate(score.tradeDate)} 기준</span>}
      </div>
      <div className="grid grid-cols-2 gap-2 sm:grid-cols-5">
        {FLOW_SCORE_COLUMNS.map((column) => {
          const value = score ? score[column.id] : null
          return (
            <div key={column.id} className="rounded-lg border border-gray-200 bg-white px-2 py-1.5">
              <div className="text-[11px] text-gray-500">{column.label}</div>
              <div className="text-sm font-semibold text-gray-900">{formatFlowScore(value)}</div>
              <div className="mt-1 h-1 rounded-full bg-gray-100" aria-hidden="true">
                <div className="h-1 rounded-full bg-gray-900" style={{ width: `${flowScoreBarPercent(value)}%` }} />
              </div>
            </div>
          )
        })}
      </div>
      <p className="mt-2 text-[11px] leading-relaxed text-gray-500">
        <span className="font-semibold text-gray-700">매수 신호가 아니에요.</span> {FLOW_SCORE_WARNING}
      </p>
    </div>
  )
}
