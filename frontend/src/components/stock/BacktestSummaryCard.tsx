import { Link } from 'react-router-dom'
import { isNotFoundStatus } from '../../api/errors'
import { useBacktestQuery } from '../../hooks/queries/useBacktest'
import {
  backtestTitle,
  describeBacktest,
  formatRankIc,
  summarizeBacktest,
  type BacktestAxisSummary,
} from '../../utils/backtestSummary'
import { LoadingSpinner } from '../common/LoadingSpinner'

// 점수를 얼마나 믿을 수 있는지. 결과가 없는 종목(해외 대부분)에는 검증되지 않았다고 그대로 알린다.
// 조회 자체가 실패했을 때는 "결과 없음"으로 잘못 말하지 않도록 그리지 않는다.
export function BacktestSummaryCard({ stockCode }: { stockCode: string }) {
  const { data, error, isLoading } = useBacktestQuery(stockCode)
  if (error && !isNotFoundStatus(error)) return null
  const axes = summarizeBacktest(data)

  return (
    <section>
      <h2 className="break-keep text-[17px] font-bold leading-snug tracking-tight text-gray-900">
        {axes ? backtestTitle(axes) : '과거에 점수가 맞았나'}
      </h2>
      {isLoading && <LoadingSpinner />}
      {!isLoading && !axes && (
        <p className="mt-1 break-keep text-sm leading-relaxed text-gray-600">
          아직 검증 결과가 없습니다. 이 종목에서 점수가 맞았는지 확인되지 않았으니 참고만 해 주세요.
        </p>
      )}
      {axes && (
        <>
          <p className="mt-1 break-keep text-[13px] leading-relaxed text-gray-600">
            점수와 20거래일 뒤 초과수익률의 관계입니다. {describeBacktest(axes)}
          </p>
          <div className="relative mt-3">
            <span aria-hidden="true" className="absolute left-1/2 top-2 h-full w-px bg-gray-500" />
            <dl>
              {axes.map((axis) => (
                <AxisRow key={axis.label} axis={axis} />
              ))}
            </dl>
          </div>
          <div aria-hidden="true" className="mt-3 flex justify-between text-xs text-gray-600">
            <span className="w-20">반대로 움직임</span>
            <span>0 관계없음</span>
            <span className="w-20 text-right">같이 움직임</span>
          </div>
          <Link
            to={`/stocks/${stockCode}/backtest`}
            className="mt-3 inline-block text-sm font-semibold text-gray-900 underline decoration-gray-300 underline-offset-4 hover:decoration-gray-900"
          >
            백테스트 자세히 보기
          </Link>
        </>
      )}
    </section>
  )
}

// -1~+1을 가로 위치(%)로 바꾼다.
const position = (value: number) => ((value + 1) / 2) * 100

function AxisRow({ axis }: { axis: BacktestAxisSummary }) {
  return (
    <div className="relative h-[58px] text-[13px] font-semibold tabular-nums text-gray-900">
      <dt className="absolute left-0 top-3">{axis.label}</dt>
      <dd>
        {/* 값이 -1에 가까워도 왼쪽의 점수 이름과 겹치지 않게 한다. */}
        <span
          className="absolute top-3 -translate-x-1/2 bg-page px-1"
          style={{ left: `clamp(84px, ${position(axis.rankIc)}%, calc(100% - 20px))` }}
        >
          {formatRankIc(axis.rankIc)}
        </span>
        <span className="sr-only">
          오차 범위 {formatRankIc(axis.low)}에서 {formatRankIc(axis.high)}
        </span>
        <span aria-hidden="true" className="absolute left-0 top-[42px] h-px w-full bg-line" />
        <span
          aria-hidden="true"
          className="absolute top-[42px] h-[7px] -translate-y-1/2 rounded-full bg-gray-900/22"
          style={{ left: `${position(axis.low)}%`, width: `${position(axis.high) - position(axis.low)}%` }}
        />
        <span
          aria-hidden="true"
          className="absolute top-[42px] h-2.5 w-2.5 -translate-x-1/2 -translate-y-1/2 rounded-full bg-gray-900"
          style={{ left: `${position(axis.rankIc)}%` }}
        />
      </dd>
    </div>
  )
}
