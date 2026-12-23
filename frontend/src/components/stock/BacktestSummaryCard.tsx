import { Link } from 'react-router-dom'
import { isNotFoundStatus } from '../../api/errors'
import { useBacktestQuery } from '../../hooks/queries/useBacktest'
import { describeBacktest, formatRankIc, summarizeBacktest } from '../../utils/backtestSummary'
import { LoadingSpinner } from '../common/LoadingSpinner'

// 점수를 얼마나 믿을 수 있는지. 결과가 없는 종목(해외 대부분)에는 검증되지 않았다고 그대로 알린다.
// 조회 자체가 실패했을 때는 "결과 없음"으로 잘못 말하지 않도록 카드를 그리지 않는다.
export function BacktestSummaryCard({ stockCode }: { stockCode: string }) {
  const { data, error, isLoading } = useBacktestQuery(stockCode)
  if (error && !isNotFoundStatus(error)) return null
  const axes = summarizeBacktest(data)

  return (
    <section className="flex flex-col rounded-xl border border-gray-200 bg-white p-4">
      <h2 className="text-sm font-semibold text-gray-900">과거에 점수가 맞았나</h2>
      {isLoading && <LoadingSpinner />}
      {!isLoading && !axes && (
        <p className="mt-2 text-sm leading-relaxed text-gray-500">
          아직 검증 결과가 없습니다. 이 종목에서 점수가 맞았는지 확인되지 않았으니 참고만 해 주세요.
        </p>
      )}
      {axes && (
        <>
          <p className="mt-1 text-xs text-gray-500">점수 순위와 20거래일 뒤 초과수익률의 상관 (−1 ~ +1)</p>
          <dl className="mt-3 flex gap-8">
            {axes.map((axis) => (
              <div key={axis.label}>
                <dt className="text-xs text-gray-500">{axis.label}</dt>
                <dd className="text-xl font-bold tabular-nums text-gray-900">{formatRankIc(axis.rankIc)}</dd>
                <dd className="text-[11px] tabular-nums text-gray-500">
                  오차 범위 {formatRankIc(axis.low)} ~ {formatRankIc(axis.high)}
                </dd>
              </div>
            ))}
          </dl>
          <p className="mt-3 text-sm leading-relaxed text-gray-700">{describeBacktest(axes)}</p>
          <Link
            to={`/stocks/${stockCode}/backtest`}
            className="mt-3 self-start text-xs font-medium text-gray-700 hover:underline"
          >
            백테스트 자세히 보기
          </Link>
        </>
      )}
    </section>
  )
}
