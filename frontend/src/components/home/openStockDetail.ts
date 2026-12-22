import type { MouseEvent } from 'react'
import type { NavigateFunction } from 'react-router-dom'

// 랭킹 행은 링크가 아니라 tr에 onClick을 붙인 구조라 cmd(맥)/ctrl(윈도) 클릭 새 탭 열기를 직접 분기한다.
export function openStockDetail(event: MouseEvent, navigate: NavigateFunction, stockCode: string) {
  const url = `/stocks/${stockCode}`
  if (event.metaKey || event.ctrlKey) {
    window.open(url, '_blank')
    return
  }
  navigate(url)
}
