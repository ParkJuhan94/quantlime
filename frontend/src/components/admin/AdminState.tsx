import type { ReactNode } from 'react'
import type { AdminTone } from '../../utils/adminJobs'

const DOT_CLASSES: Record<AdminTone, string> = {
  ok: 'bg-green-600',
  warn: 'bg-amber-500',
  bad: 'bg-red-600',
  run: 'bg-gray-900',
  none: 'bg-gray-300',
}

const TEXT_CLASSES: Record<AdminTone, string> = {
  ok: 'text-gray-700',
  warn: 'text-amber-700',
  bad: 'text-red-700',
  run: 'text-gray-900',
  none: 'text-gray-500',
}

// 점과 글자로 상태를 보여준다. 색만으로 구분하지 않도록 글자에 상태를 항상 함께 쓴다.
export function AdminState({ tone, children }: { tone: AdminTone; children: ReactNode }) {
  return (
    <span className={`inline-flex items-center gap-1.5 text-xs font-semibold ${TEXT_CLASSES[tone]}`}>
      <span aria-hidden="true" className={`h-2 w-2 shrink-0 rounded-full ${DOT_CLASSES[tone]}`} />
      {children}
    </span>
  )
}
