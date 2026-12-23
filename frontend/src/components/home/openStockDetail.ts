import type { MouseEvent } from 'react'
import type { NavigateFunction } from 'react-router-dom'

// 랭킹 행의 빈 곳을 눌렀을 때 쓴다. tr은 링크가 될 수 없어 cmd(맥)/ctrl(윈도) 클릭 새 탭 열기를 직접 분기한다.
// 키보드와 화면 낭독기는 행 안의 종목명 링크를 쓴다(링크 클릭은 행까지 올라오지 않게 막아 두 번 이동하지 않는다).
export function openStockDetail(event: MouseEvent, navigate: NavigateFunction, stockCode: string) {
  const url = `/stocks/${stockCode}`
  if (event.metaKey || event.ctrlKey) {
    window.open(url, '_blank')
    return
  }
  navigate(url)
}
