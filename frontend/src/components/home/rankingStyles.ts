// 스코어 랭킹과 시세 정렬(ADMIN) 표가 같이 쓰는 모양. 가리킨 행의 배경은 표 양옆으로 8px 넓혀 글자가 배경 끝에 붙지 않게 한다.
export const HEAD_ROW =
  'whitespace-nowrap border-b border-gray-900 text-[13px] text-gray-600 [&>th]:pb-2 [&>th]:font-medium'
export const BODY_ROW =
  'border-b border-line [&>td]:h-[52px] @min-[500px]:[&>td]:h-[47px] hover:bg-selected ' +
  'hover:[&>td:first-child]:shadow-[-8px_0_0_var(--color-selected)] hover:[&>td:last-child]:shadow-[8px_0_0_var(--color-selected)]'
