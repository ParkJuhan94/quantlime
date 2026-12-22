import { QUADRANT_LINE_COLORS, quadrantOf } from '../../utils/quadrantStyle'
import { formatScoreDate } from '../../utils/scoreFormat'
import type { TrailPoint } from '../../utils/scoreHistory'

// 화면 위치(왼쪽 위부터)대로 놓은 네 상태 - 가로는 추세추종(오른쪽이 상승), 세로는 평균회귀(위가 눌림)로 QuadrantSquare와 같다.
const AREAS = [
  { quadrant: '낙폭과대·위험', className: 'bg-blue-50 items-start justify-start' },
  { quadrant: '상승추세 눌림목', className: 'bg-red-50 items-start justify-end' },
  { quadrant: '하락추세 반등실패', className: 'bg-blue-100 items-end justify-start' },
  { quadrant: '추세 연장·과열', className: 'bg-orange-100/60 items-end justify-end' },
]

// 최근 거래일 동안 종목이 네 상태 사이를 어떻게 옮겨 왔는지. 오래된 점일수록 옅고 마지막 점이 현재다.
export function QuadrantTrail({ trail }: { trail: TrailPoint[] }) {
  const lastIndex = trail.length - 1

  return (
    <section className="flex flex-col rounded-xl border border-gray-200 bg-white p-4">
      <h2 className="text-sm font-semibold text-gray-900">최근 {trail.length}거래일 이동 경로</h2>
      <p className="mt-2 text-xs text-gray-500">큰 점이 지금 위치예요</p>
      <div
        role="img"
        aria-label={`${formatScoreDate(trail[0].scoreDate)}부터 ${formatScoreDate(trail[lastIndex].scoreDate)}까지 두 점수의 이동 경로`}
        className="relative mt-3 min-h-60 flex-1 overflow-hidden rounded-lg"
      >
        <div className="absolute inset-0 grid grid-cols-2 grid-rows-2 gap-px bg-white">
          {AREAS.map(({ quadrant, className }) => (
            <span key={quadrant} className={`flex p-2 text-[11px] font-medium text-gray-500 ${className}`}>
              {quadrant}
            </span>
          ))}
        </div>
        {/* 0점·100점의 점이 모서리에서 잘리지 않게 안쪽으로 조금 들여 그린다. */}
        <div className="absolute inset-2.5">
          <svg
            viewBox="0 0 100 100"
            preserveAspectRatio="none"
            className="absolute inset-0 h-full w-full overflow-visible"
          >
            <path
              d={trail
                .map((point, index) => `${index ? 'L' : 'M'}${point.trendScore} ${100 - point.meanReversionScore}`)
                .join('')}
              fill="none"
              className="stroke-gray-400"
              strokeWidth="1.5"
              strokeLinejoin="round"
              vectorEffect="non-scaling-stroke"
            />
          </svg>
          {trail.map((point, index) => {
            const isCurrent = index === lastIndex
            const quadrant = quadrantOf(point.trendScore, point.meanReversionScore)
            return (
              <span
                key={point.scoreDate}
                className={`absolute -translate-x-1/2 -translate-y-1/2 rounded-full ${
                  isCurrent ? 'h-4 w-4 border-2 border-white shadow' : 'h-1.5 w-1.5'
                }`}
                style={{
                  left: `${point.trendScore}%`,
                  top: `${100 - point.meanReversionScore}%`,
                  backgroundColor: quadrant ? QUADRANT_LINE_COLORS[quadrant] : undefined,
                  opacity: isCurrent ? 1 : 0.35 + (index / trail.length) * 0.55,
                }}
              />
            )
          })}
        </div>
      </div>
      <div className="mt-1 flex justify-between text-[11px] text-gray-400">
        <span>← 하락추세</span>
        <span>상승추세 →</span>
      </div>
    </section>
  )
}
