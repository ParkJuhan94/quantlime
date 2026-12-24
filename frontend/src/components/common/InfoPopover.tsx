import { useId, useRef, type ReactNode } from 'react'

const WIDTH = 260
const EDGE = 8

// 라벨 옆 i 아이콘 설명 팝업. 마우스는 올리면, 터치·키보드는 누르면 열린다(바깥을 누르거나 Esc면 닫힘).
// 브라우저 Popover API로 최상위 레이어에 띄워, 스크롤 박스(랭킹표) 안에서도 잘리지 않는다.
export function InfoPopover({ label, children }: { label: string; children: ReactNode }) {
  const id = useId()
  const buttonRef = useRef<HTMLButtonElement>(null)
  const popoverRef = useRef<HTMLDivElement>(null)

  function place() {
    const button = buttonRef.current
    const popover = popoverRef.current
    if (!button || !popover) return
    const rect = button.getBoundingClientRect()
    const maxLeft = document.documentElement.clientWidth - WIDTH - EDGE
    popover.style.left = `${Math.max(EDGE, Math.min(rect.left + rect.width / 2 - WIDTH / 2, maxLeft))}px`
    popover.style.top = `${rect.bottom + 6}px`
  }

  return (
    <span
      className="inline-flex align-middle"
      onPointerEnter={(event) => event.pointerType === 'mouse' && popoverRef.current?.showPopover()}
      onPointerLeave={(event) => event.pointerType === 'mouse' && popoverRef.current?.hidePopover()}
    >
      <button
        ref={buttonRef}
        type="button"
        aria-label={`${label} 설명`}
        popoverTarget={id}
        popoverTargetAction="show"
        className="relative p-1 text-gray-400 transition hover:text-gray-600 pointer-coarse:after:absolute pointer-coarse:after:-inset-3"
      >
        <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
          <circle cx="12" cy="12" r="9" />
          <path d="M12 11v5.5" strokeLinecap="round" />
          <circle cx="12" cy="8" r="0.75" fill="currentColor" stroke="none" />
        </svg>
      </button>
      <div
        ref={popoverRef}
        id={id}
        popover="auto"
        onBeforeToggle={(event) => event.newState === 'open' && place()}
        style={{ width: WIDTH }}
        className="fixed inset-auto m-0 whitespace-normal rounded-lg border border-gray-200 bg-white p-3 text-left text-xs font-normal leading-relaxed text-gray-600 shadow-lg"
      >
        {children}
      </div>
    </span>
  )
}
