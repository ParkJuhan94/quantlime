// 국내 주식 상승/하락 관례(빨강/파랑)를 그대로 따르는 방향성 데이터라
// 강조색 없이 색으로만 의미를 전달한다(frontend/CLAUDE.md 참고).
export const STANCE_STYLES: Record<string, string> = {
  BULLISH: 'bg-red-100 text-red-700',
  BEARISH: 'bg-blue-100 text-blue-700',
  NEUTRAL: 'bg-gray-200 text-gray-700',
  MENTIONED: 'bg-gray-100 text-gray-600',
}

export const STANCE_LABELS: Record<string, string> = {
  BULLISH: '긍정',
  BEARISH: '부정',
  NEUTRAL: '중립',
  MENTIONED: '언급',
}
