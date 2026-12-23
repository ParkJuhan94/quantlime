import { useState } from 'react'
import { openSectionStorage, type CollapsibleSectionId } from '../storage/openSectionStorage'

// 섹션을 펼쳤는지와 접기/펼치기. 마지막 상태를 이 브라우저에 기억한다.
export function useSectionOpen(id: CollapsibleSectionId) {
  const [open, setOpen] = useState(() => openSectionStorage.isOpen(id))

  function toggle() {
    openSectionStorage.write(id, !open)
    setOpen(!open)
  }

  return { open, toggle }
}
