import type { ReactNode } from 'react'

interface AdminPageHeaderProps {
  title: string
  children: ReactNode
  // 제목 오른쪽에 둘 탭이나 버튼
  action?: ReactNode
}

export function AdminPageHeader({ title, children, action }: AdminPageHeaderProps) {
  return (
    <header className="flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-2xl font-bold text-gray-900">{title}</h1>
        <p className="mt-1 max-w-3xl text-sm text-gray-500">{children}</p>
      </div>
      {action}
    </header>
  )
}
