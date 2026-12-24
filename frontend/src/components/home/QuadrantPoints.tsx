import { memo, useEffect, useRef } from 'react'
import { useTheme } from '../../hooks/useTheme'
import { QUADRANT_COLOR_VARS } from '../../utils/quadrantStyle'
import type { MapSize, PlacedPoint } from '../../utils/signalMap'

interface QuadrantPointsProps {
  quadrant: string
  points: PlacedPoint[]
  size: MapSize
  radius: number
  opacity: number
}

/** 한 구역의 점. 구역마다 따로 커지므로 canvas도 나눴고, 커질 때 다시 그리지 않도록 memo로 감쌌다. */
export const QuadrantPoints = memo(function QuadrantPoints({
  quadrant,
  points,
  size,
  radius,
  opacity,
}: QuadrantPointsProps) {
  const { theme } = useTheme()
  const canvasRef = useRef<HTMLCanvasElement>(null)

  useEffect(() => {
    const canvas = canvasRef.current
    const context = canvas?.getContext('2d')
    if (!canvas || !context || size.width === 0) return
    const ratio = window.devicePixelRatio || 1
    canvas.width = Math.round(size.width * ratio)
    canvas.height = Math.round(size.height * ratio)
    context.scale(ratio, ratio)
    context.fillStyle = getComputedStyle(canvas).getPropertyValue(QUADRANT_COLOR_VARS[quadrant])
    context.globalAlpha = opacity
    for (const point of points) {
      context.beginPath()
      context.arc(point.x, point.y, radius, 0, Math.PI * 2)
      context.fill()
    }
    // theme은 값으로 쓰지 않지만, 바뀌면 CSS 변수의 색이 달라져 다시 그려야 한다.
  }, [quadrant, points, size, radius, opacity, theme])

  return <canvas ref={canvasRef} className="absolute inset-0 h-full w-full" />
})
