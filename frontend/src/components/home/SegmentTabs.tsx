/** 홈의 국내/해외, 정렬처럼 여러 개 중 하나를 고르는 버튼 묶음. 선택은 배경색으로 표시한다. */
export function SegmentTabs<T extends string>({
  label,
  options,
  value,
  onChange,
}: {
  label: string
  options: { key: T; label: string }[]
  value: T
  onChange: (value: T) => void
}) {
  return (
    <div role="group" aria-label={label} className="flex shrink-0 gap-0.5">
      {options.map((option) => (
        <button
          key={option.key}
          type="button"
          onClick={() => onChange(option.key)}
          aria-pressed={value === option.key}
          className={`whitespace-nowrap rounded-lg px-3 py-[7px] text-sm transition ${
            value === option.key ? 'bg-selected font-semibold text-gray-900' : 'font-medium text-gray-600'
          }`}
        >
          {option.label}
        </button>
      ))}
    </div>
  )
}
