import type { Stance } from '../../types/expertOpinion'

// 국내 관례대로 오르는 쪽이 빨강, 내리는 쪽이 파랑. 색만으로 구분하지 않게 글자를 늘 함께 둔다.
const STANCE_CLASS: Record<Stance, string> = {
  OPTIMISTIC: 'bg-red-100 text-red-700',
  NEUTRAL: 'bg-selected text-gray-700',
  PESSIMISTIC: 'bg-blue-100 text-blue-700',
}

export function StanceLabel({ stance, children }: { stance: Stance; children: string }) {
  return (
    <span className={`whitespace-nowrap rounded-md px-2 py-0.5 text-xs font-bold ${STANCE_CLASS[stance]}`}>
      {children}
    </span>
  )
}
