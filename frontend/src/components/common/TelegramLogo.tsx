// 텔레그램 요약 페이지와 헤더 메뉴에 쓰는 마크. 외부 아이콘 팩 없이 공식 브랜드 컬러만 입힌 최소 형태로 직접 그린다.
export function TelegramLogo({ className = 'h-5 w-5' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
      <circle cx="12" cy="12" r="12" fill="#26A5E4" />
      <path
        d="m5.6 11.9 11.2-4.3c.52-.2.98.13.8.9l-1.9 8.9c-.14.63-.51.78-1.03.49l-2.85-2.1-1.37 1.32c-.15.15-.28.28-.57.28l.2-2.9 5.3-4.79c.23-.2-.05-.32-.35-.11l-6.55 4.13-2.83-.89c-.61-.19-.62-.61.14-.9Z"
        fill="#fff"
      />
    </svg>
  )
}
