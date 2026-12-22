// 랭킹 행의 관심종목 하트 - 종목상세 하트 버튼과 같은 border+배경 박스 스타일이다.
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
      className={`shrink-0 rounded-lg border p-1 transition disabled:cursor-not-allowed disabled:opacity-50 ${
        isWatched ? 'border-red-200 bg-red-50 hover:bg-red-100' : 'border-gray-200 hover:bg-gray-50'
      }`}
    >
      <svg
        width="14"
        height="14"
        viewBox="0 0 24 24"
        className={isWatched ? 'fill-red-600 stroke-red-600' : 'fill-none stroke-gray-300'}
        strokeWidth="2"
      >
        <path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 1 0-7.8 7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8Z" />
      </svg>
    </button>
  )
}
