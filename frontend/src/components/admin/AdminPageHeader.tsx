import type { ReactNode } from 'react'

interface AdminPageHeaderProps {
  title: string
  children: ReactNode
}

export function AdminPageHeader({ title, children }: AdminPageHeaderProps) {
  return (
    <header>
      <h1 className="text-2xl font-bold text-gray-900">{title}</h1>
      <p className="mt-1 max-w-3xl text-sm text-gray-500">{children}</p>
    </header>
  )
}
