import { useEffect, type ReactNode } from 'react'

interface AdminPageHeaderProps {
  title: string
  children: ReactNode
  // 제목 오른쪽에 둘 탭이나 버튼
  action?: ReactNode
}

export function AdminPageHeader({ title, children, action }: AdminPageHeaderProps) {
  // 관리자 탭을 여러 개 열어 두고 구분할 수 있게 한다. 떠날 때는 원래 제목으로 되돌린다
  useEffect(() => {
    const previous = document.title
    document.title = `${title} | 퀀트라임 관리자`
    return () => {
      document.title = previous
    }
  }, [title])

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
