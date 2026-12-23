import { beforeEach, describe, expect, it, vi } from 'vitest'
import { openSectionStorage } from './openSectionStorage'

describe('openSectionStorage', () => {
  const store = new Map<string, string>()

  beforeEach(() => {
    store.clear()
    vi.stubGlobal('localStorage', {
      getItem: (key: string) => store.get(key) ?? null,
      setItem: (key: string, value: string) => store.set(key, value),
    })
  })

  it('저장값이 없으면 접혀 있다', () => {
    expect(openSectionStorage.isOpen('stock-chart')).toBe(false)
  })

  it('섹션마다 따로 기억하고, 다시 접으면 그 섹션만 접힌다', () => {
    openSectionStorage.write('stock-chart', true)
    openSectionStorage.write('home-indices', true)
    openSectionStorage.write('stock-chart', false)

    expect(openSectionStorage.isOpen('stock-chart')).toBe(false)
    expect(openSectionStorage.isOpen('home-indices')).toBe(true)
  })

  it('저장값이 깨졌거나 저장소가 막혀 있어도 접힌 상태로 읽는다', () => {
    store.set('ql_open_sections', '{"stock-chart":')
    expect(openSectionStorage.isOpen('stock-chart')).toBe(false)

    vi.stubGlobal('localStorage', {
      getItem: () => {
        throw new Error('blocked')
      },
    })
    expect(openSectionStorage.isOpen('stock-chart')).toBe(false)
    expect(() => openSectionStorage.write('stock-chart', true)).not.toThrow()
  })
})
