import { useId, type ReactNode } from 'react'

interface CollapsibleSectionProps {
  title: string
  open: boolean
  onToggle: () => void
  // plain은 카드 테두리 없이 작은 제목만 둔다(검색창처럼 이미 패널 안에 있을 때)
  plain?: boolean
  children: ReactNode
}

// 제목 줄을 눌러 접고 펴는 섹션. 접혀 있으면 내용을 아예 그리지 않아 그 안의 조회도 나가지 않는다.
export function CollapsibleSection({ title, open, onToggle, plain = false, children }: CollapsibleSectionProps) {
  const contentId = useId()
  return (
    <section className={plain ? undefined : 'rounded-xl border border-gray-200 bg-white'}>
      <h2>
        <button
          type="button"
          aria-expanded={open}
          aria-controls={open ? contentId : undefined}
          onClick={onToggle}
          className={`flex w-full items-center justify-between gap-2 text-left font-semibold ${
            plain
              ? 'rounded-lg py-1 text-xs text-gray-500'
              : 'rounded-xl bg-white px-4 py-3 text-sm text-gray-900 hover:bg-gray-50'
          }`}
        >
          {title}
          <svg
            aria-hidden="true"
            width="16"
            height="16"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
            className={`shrink-0 text-gray-500 transition-transform motion-reduce:transition-none ${open ? 'rotate-180' : ''}`}
          >
            <path d="m6 9 6 6 6-6" />
          </svg>
        </button>
      </h2>
      {open && (
        <div id={contentId} className={plain ? 'pt-1' : 'px-4 pb-4 pt-1'}>
          {children}
        </div>
      )}
    </section>
  )
}
