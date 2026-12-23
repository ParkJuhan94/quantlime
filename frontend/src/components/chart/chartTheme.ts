import type { Theme } from '../../storage/themeStorage'

// lightweight-charts는 색을 CSS가 아니라 JS 옵션으로 받아서 index.css의 다크
// 팔레트가 닿지 않는다. 라이트 값은 기존 하드코딩과 같고, 다크 값은 index.css의
// 카드(white)/gray 스케일에 맞춘 것이다. up/down은 봉, upSoft/downSoft는 거래량·MACD 막대.
const PALETTE = {
  light: {
    text: '#374151',
    background: '#ffffff',
    grid: '#f3f4f6',
    border: '#e5e7eb',
    up: '#dc2626',
    down: '#2563eb',
    upSoft: 'rgba(220, 38, 38, 0.5)',
    downSoft: 'rgba(37, 99, 235, 0.5)',
  },
  dark: {
    text: '#b3bce0',
    background: '#24273a',
    grid: '#2b2f44',
    border: '#363a4f',
    up: '#ed8796',
    down: '#8aadf4',
    upSoft: 'rgba(237, 135, 150, 0.5)',
    downSoft: 'rgba(138, 173, 244, 0.5)',
  },
} as const

export function chartPalette(theme: Theme) {
  return PALETTE[theme]
}
