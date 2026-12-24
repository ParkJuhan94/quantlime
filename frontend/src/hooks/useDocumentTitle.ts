import { useEffect } from 'react'

/** 여러 화면을 탭으로 열어 두고 구분할 수 있게 탭 제목을 바꾼다. 떠날 때는 원래 제목으로 되돌린다. */
export function useDocumentTitle(title: string | null) {
  useEffect(() => {
    if (!title) return
    const previous = document.title
    document.title = title
    return () => {
      document.title = previous
    }
  }, [title])
}
