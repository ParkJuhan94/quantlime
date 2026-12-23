import { QUADRANT_DOT_STYLES } from '../../utils/quadrantStyle'

// 신호 지도에서 네 상태가 놓이는 자리(왼쪽 위부터 가로로).
const CELLS = ['낙폭과대·위험', '상승추세 눌림목', '하락추세 반등실패', '추세 연장·과열']

/** 신호 지도를 2x2로 줄인 상태 기호. 색을 구분하지 못해도 칠해진 자리로 상태를 알 수 있다. */
export function QuadrantGlyph({ quadrant, large = false }: { quadrant: string | null; large?: boolean }) {
  return (
    <span aria-hidden="true" className={`inline-grid shrink-0 grid-cols-2 ${large ? 'gap-0.5' : 'gap-[1.5px]'}`}>
      {CELLS.map((cell) => (
        <span
          key={cell}
          className={`${large ? 'h-[11px] w-[11px]' : 'h-1.5 w-1.5'} rounded-[1px] ${cell === quadrant ? QUADRANT_DOT_STYLES[cell] : 'bg-gray-900/12'}`}
        />
      ))}
    </span>
  )
}
