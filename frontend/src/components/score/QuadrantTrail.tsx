import { QUADRANT_LINE_COLORS, quadrantOf } from '../../utils/quadrantStyle'
import { formatScoreDate } from '../../utils/scoreFormat'
import type { TrailPoint } from '../../utils/scoreHistory'

// 화면 위치(왼쪽 위부터)대로 놓은 네 상태 - 가로는 추세추종(오른쪽이 상승), 세로는 평균회귀(위가 눌림)로 QuadrantGlyph와 같다.
const AREAS = [
  { quadrant: '낙폭과대·위험', className: 'left-2 top-1.5' },
  { quadrant: '상승추세 눌림목', className: 'right-2 top-1.5' },
  { quadrant: '하락추세 반등실패', className: 'bottom-1.5 left-2' },
  { quadrant: '추세 연장·과열', className: 'bottom-1.5 right-2' },
]
const RECENT_DAYS = 5
// 최근 구간의 시작과 지금이 이보다 가까우면(점수 단위) 날짜 이름표를 생략한다.
const LABEL_DISTANCE = 6
// 이름표 둘이 같은 쪽에 놓일 때는 더 떨어져 있어야 겹치지 않는다.
const SAME_SIDE_DISTANCE = 22

/** 위아래 끝에 있는 점의 이름표는 상자 밖으로 나가지 않게 안쪽에 둔다. */
function labelAbove({ meanReversionScore }: TrailPoint, preferred: boolean): boolean {
  if (meanReversionScore >= 85) return false
  if (meanReversionScore <= 15) return true
  return preferred
}

const linePath = (points: TrailPoint[]) =>
  points.map((point, index) => `${index ? 'L' : 'M'}${point.trendScore} ${100 - point.meanReversionScore}`).join('')

/** 최근 거래일 동안 종목이 네 상태 사이를 어떻게 옮겨 왔는지. 최근 5거래일만 진하게 그린다. */
export function QuadrantTrail({ trail }: { trail: TrailPoint[] }) {
  const recent = trail.slice(-RECENT_DAYS)
  const earlier = trail.slice(0, trail.length - RECENT_DAYS + 1)
  const start = recent[0]
  const now = recent[recent.length - 1]
  const distance = Math.hypot(now.trendScore - start.trendScore, now.meanReversionScore - start.meanReversionScore)
  // 두 이름표를 서로 반대쪽에 두어 겹치지 않게 한다.
  const nowAbove = labelAbove(now, now.meanReversionScore >= start.meanReversionScore)
  const startAbove = labelAbove(start, !nowAbove)
  const showStart = distance >= (startAbove === nowAbove ? SAME_SIDE_DISTANCE : LABEL_DISTANCE)

  return (
    <figure>
      <div
        role="img"
        aria-label={`${formatScoreDate(trail[0].scoreDate)}부터 ${formatScoreDate(now.scoreDate)}까지 두 점수의 이동 경로`}
        className="relative h-[236px] rounded-lg border border-line"
      >
        <span className="absolute left-1/2 top-0 h-full w-px bg-gray-300" />
        <span className="absolute left-0 top-1/2 h-px w-full bg-gray-300" />
        {AREAS.map(({ quadrant, className }) => (
          <span key={quadrant} className={`absolute text-xs text-gray-600 ${className}`}>
            {quadrant}
          </span>
        ))}
        {/* 0점·100점의 점이 테두리에 걸리지 않게 안쪽으로 조금 들여 그린다. */}
        <div className="absolute inset-2">
          <svg
            viewBox="0 0 100 100"
            preserveAspectRatio="none"
            className="absolute inset-0 h-full w-full overflow-visible"
          >
            {earlier.length > 1 && (
              <path
                d={linePath(earlier)}
                fill="none"
                className="stroke-gray-400"
                strokeOpacity="0.7"
                strokeWidth="1.3"
                strokeLinejoin="round"
                vectorEffect="non-scaling-stroke"
              />
            )}
            <path
              d={linePath(recent)}
              fill="none"
              className="stroke-gray-900"
              strokeWidth="1.8"
              strokeLinejoin="round"
              vectorEffect="non-scaling-stroke"
            />
          </svg>
          {recent.map((point) => {
            const quadrant = quadrantOf(point.trendScore, point.meanReversionScore)
            return (
              <span
                key={point.scoreDate}
                className={`absolute -translate-x-1/2 -translate-y-1/2 rounded-full ${
                  point === now ? 'h-3.5 w-3.5 border-2 border-gray-900' : 'h-1.5 w-1.5'
                }`}
                style={{
                  left: `${point.trendScore}%`,
                  top: `${100 - point.meanReversionScore}%`,
                  backgroundColor: quadrant ? QUADRANT_LINE_COLORS[quadrant] : undefined,
                }}
              />
            )
          })}
          {showStart && (
            <PointLabel point={start} above={startAbove} className="text-gray-600">
              {formatScoreDate(start.scoreDate)}
            </PointLabel>
          )}
          <PointLabel point={now} above={nowAbove} className="font-semibold text-gray-900">
            지금
          </PointLabel>
        </div>
      </div>
      <figcaption className="mt-2 break-keep text-[13px] text-gray-600">
        {earlier.length > 1
          ? `진한 선이 최근 ${recent.length}거래일, 옅은 선이 그 앞 ${trail.length - recent.length}거래일입니다.`
          : `최근 ${trail.length}거래일의 이동 경로입니다.`}
      </figcaption>
    </figure>
  )
}

function PointLabel({
  point,
  above,
  className,
  children,
}: {
  point: TrailPoint
  above: boolean
  className: string
  children: React.ReactNode
}) {
  // 위아래 끝에서는 모서리의 구역 이름까지 비켜 간다.
  const offset = Math.abs(point.meanReversionScore - 50) > 40 ? 22 : 9
  return (
    <span
      className={`absolute whitespace-nowrap rounded bg-page/80 px-1 text-xs leading-4 ${className}`}
      style={{
        left: `clamp(26px, ${point.trendScore}%, calc(100% - 26px))`,
        top: `${100 - point.meanReversionScore}%`,
        transform: `translate(-50%, ${above ? `calc(-100% - ${offset}px)` : `${offset}px`})`,
      }}
    >
      {children}
    </span>
  )
}
