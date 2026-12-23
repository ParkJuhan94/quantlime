// 접었다 펼 수 있는 섹션. 처음에는 모두 접혀 있고, 펼친 섹션만 저장한다.
export type CollapsibleSectionId = 'home-indices' | 'stock-chart' | 'stock-investors' | 'search-sectors'

const KEY = 'ql_open_sections'

function readAll(): string[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(KEY) ?? '[]')
    return Array.isArray(parsed) ? parsed.filter((id) => typeof id === 'string') : []
  } catch {
    return []
  }
}

function isOpen(id: CollapsibleSectionId): boolean {
  return readAll().includes(id)
}

function write(id: CollapsibleSectionId, open: boolean): void {
  try {
    const others = readAll().filter((saved) => saved !== id)
    localStorage.setItem(KEY, JSON.stringify(open ? [...others, id] : others))
  } catch {
    // 저장에 실패해도 이번 방문 동안은 화면에 적용된다.
  }
}

export const openSectionStorage = { isOpen, write }
