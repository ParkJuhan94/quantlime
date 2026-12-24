// 사분면(추세추종 x 평균회귀) 4가지 라벨의 색상 매핑. 국내 주식 관례(상승=빨강,
// 하락=파랑, CLAUDE.md §7)를 따르되, 같은 방향 안에서도 좋은/주의 신호를
// 채도로 구분한다 - 추세와 단기 지표가 같은 방향(둘 다 긍정 또는 둘 다
// 부정)일 때 더 진한 색, 서로 엇갈릴 때 옅은 색을 쓴다.
export const QUADRANT_LINE_COLORS: Record<string, string> = {
  '상승추세 눌림목': 'var(--color-red-600)', // 추세도 강세, 단기 되돌림도 매수 신호(가장 긍정적)
  '추세 연장·과열': 'var(--color-orange-400)', // 추세는 강세지만 단기 과열
  '낙폭과대·위험': 'var(--color-blue-300)', // 단기 반등 조짐은 있으나 추세 자체는 약세
  '하락추세 반등실패': 'var(--color-blue-600)', // 추세도 단기도 약세(가장 부정적)
}

export const QUADRANT_BADGE_STYLES: Record<string, string> = {
  '상승추세 눌림목': 'bg-red-100 text-red-700',
  '추세 연장·과열': 'bg-orange-100 text-orange-700',
  '낙폭과대·위험': 'bg-blue-100 text-blue-700',
  '하락추세 반등실패': 'bg-blue-600 text-white',
}

export const QUADRANT_ORDER = ['상승추세 눌림목', '추세 연장·과열', '낙폭과대·위험', '하락추세 반등실패']

// 랭킹 API의 quadrant 파라미터 값.
export const QUADRANT_CODES: Record<string, string> = {
  '상승추세 눌림목': 'trend_up_oversold',
  '추세 연장·과열': 'trend_up_overbought',
  '낙폭과대·위험': 'trend_down_oversold',
  '하락추세 반등실패': 'trend_down_overbought',
}

// 주소의 state 값을 상태 이름으로 바꾼다. 모르는 값이면 null이다.
export function quadrantFromCode(code: string | null): string | null {
  return QUADRANT_ORDER.find((quadrant) => QUADRANT_CODES[quadrant] === code) ?? null
}

export const QUADRANT_DOT_STYLES: Record<string, string> = {
  '상승추세 눌림목': 'bg-red-600',
  '추세 연장·과열': 'bg-orange-400',
  '낙폭과대·위험': 'bg-blue-300',
  '하락추세 반등실패': 'bg-blue-600',
}

// canvas는 클래스를 못 쓰므로 QUADRANT_DOT_STYLES와 같은 색을 CSS 변수로 읽는다(다크 모드 값이 함께 따라온다).
export const QUADRANT_COLOR_VARS: Record<string, string> = {
  '상승추세 눌림목': '--color-red-600',
  '추세 연장·과열': '--color-orange-400',
  '낙폭과대·위험': '--color-blue-300',
  '하락추세 반등실패': '--color-blue-600',
}

// 랭킹 응답에는 사분면이 없어 두 점수로 가른다 - 퀀트 엔진(scorer.py _classify_quadrant)과 같은 기준(각각 50 초과)을
// 유지해야 종목 상세·알림의 상태 이름과 어긋나지 않는다.
export function quadrantOf(trendScore: number | null, meanReversionScore: number | null): string | null {
  if (trendScore == null || meanReversionScore == null) return null
  if (trendScore > 50) return meanReversionScore > 50 ? '상승추세 눌림목' : '추세 연장·과열'
  return meanReversionScore > 50 ? '낙폭과대·위험' : '하락추세 반등실패'
}

// 상태를 풀어 쓴 설명. 홈 지도와 종목 상세가 같은 문구를 쓴다. 매매 의견으로 읽히는 표현은 넣지 않는다.
export const QUADRANT_GUIDES: Record<string, string> = {
  '상승추세 눌림목': '오르는 흐름 속에서 평소보다 눌린 상태',
  '추세 연장·과열': '오르는 흐름이 이어져 단기로 과열된 상태',
  '낙폭과대·위험': '내리는 흐름 속에서 많이 떨어진 상태',
  '하락추세 반등실패': '내리는 흐름인데 단기로는 눌리지 않은 상태',
}
