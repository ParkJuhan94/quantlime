// 백엔드 스코어는 소수점 10자리 이상의 원시 double로 내려온다
// (예: 43.91018446890717). 화면엔 소수 1자리로 반올림해 보여준다 -
// 반올림 안 하면 보기 안 좋을 뿐 아니라, 랭킹 테이블에서는 긴 숫자가
// 컬럼 폭을 밀어내 좁은 화면에서 가로 스크롤을 유발하기도 했다.
export function formatScore(score: number | null | undefined): string {
  return score != null ? score.toFixed(1) : '-'
}

// scoreDate는 "yyyy-MM-dd" 문자열로 내려온다(ScoreResponse.scoreDate,
// @JsonFormat 고정 - 백엔드 컨벤션). new Date()로 파싱하면 UTC 자정
// 기준이라 타임존에 따라 하루 밀릴 수 있어 문자열을 직접 쪼갠다.
export function formatScoreDate(dateStr: string | null | undefined): string {
  if (!dateStr) return '-'
  const [, month, day] = dateStr.split('-')
  return `${Number(month)}월 ${Number(day)}일`
}

// 백분위(0~100, 높을수록 상위)를 "상위 N%"로 - 반올림하면 "상위 0.0%"가 되는 1등권은 "최상위"로 쓴다.
export function formatTopPercent(percentile: number | null | undefined): string {
  if (percentile == null) return '-'
  const top = 100 - percentile
  return top < 0.1 ? '최상위' : `상위 ${top.toFixed(1)}%`
}
