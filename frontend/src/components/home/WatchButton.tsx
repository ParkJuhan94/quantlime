// 랭킹 행 맨 오른쪽과 종목 상세 이름 옆의 관심종목 하트. 그림은 18px이지만 누르는 영역은 44px로 넓힌다.
export function WatchButton({
  stockCode,
  isWatched,
  disabled = false,
  onToggleWatch,
}: {
  stockCode: string
  isWatched: boolean
  disabled?: boolean
  onToggleWatch: (stockCode: string) => void
}) {
  return (
    <button
      type="button"
      disabled={disabled}
      aria-label={isWatched ? '관심종목에서 삭제' : '관심종목에 추가'}
      onClick={(event) => {
        event.stopPropagation()
        onToggleWatch(stockCode)
      }}
      className="flex h-11 w-11 items-center justify-end disabled:cursor-not-allowed disabled:opacity-50"
    >
      <svg
        width="18"
        height="18"
        viewBox="0 0 24 24"
        className={isWatched ? 'fill-red-600 stroke-red-600' : 'fill-none stroke-gray-500'}
        strokeWidth="1.6"
      >
        <path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 1 0-7.8 7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8Z" />
      </svg>
    </button>
  )
}
