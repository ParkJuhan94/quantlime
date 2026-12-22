import { QUADRANT_DOT_STYLES, quadrantOf } from '../../utils/quadrantStyle'

// 두 점수에서의 위치를 보여주는 작은 사각형 - 가로는 추세추종(오른쪽이 강세), 세로는 평균회귀(위가 눌림)다.
// 점이 모서리를 벗어나지 않게 10~90으로 가둔다. 점수가 없으면 십자선만 그린다.
export function QuadrantSquare({
  trendScore,
  meanReversionScore,
}: {
  trendScore: number | null
  meanReversionScore: number | null
}) {
  const quadrant = quadrantOf(trendScore, meanReversionScore)
  const clamp = (value: number) => Math.min(90, Math.max(10, value))

  return (
    <span aria-hidden="true" className="relative inline-block h-7 w-7 shrink-0 rounded-lg bg-gray-100">
      <span className="absolute left-1/2 top-0 h-full w-px bg-gray-300" />
      <span className="absolute left-0 top-1/2 h-px w-full bg-gray-300" />
      {quadrant && (
        <span
          className={`absolute h-2 w-2 -translate-x-1/2 -translate-y-1/2 rounded-full ${QUADRANT_DOT_STYLES[quadrant]}`}
          style={{ left: `${clamp(trendScore ?? 0)}%`, top: `${clamp(100 - (meanReversionScore ?? 0))}%` }}
        />
      )}
    </span>
  )
}
