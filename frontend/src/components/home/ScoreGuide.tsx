const ITEMS = [
  { title: '추세추종', body: '오르는 흐름이 얼마나 뚜렷한지 봅니다. 높을수록 상승추세입니다.' },
  { title: '평균회귀', body: '평소보다 얼마나 눌렸는지 봅니다. 높을수록 많이 눌렸고, 낮을수록 과열입니다.' },
  {
    title: '등급과 상대 순위',
    body: '등급은 두 점수를 합친 절대 기준이라 시장이 나쁜 날에는 매수 등급이 줄어듭니다. "상위 N%"는 같은 날 국내/해외 종목 대비 순위입니다.',
  },
]

export function ScoreGuide() {
  return (
    <details>
      <summary className="w-max text-[13px] font-medium text-gray-600">점수 읽는 법</summary>
      <div className="mt-2 grid gap-4 rounded-2xl border border-gray-100 bg-white p-4 md:grid-cols-3">
        {ITEMS.map((item) => (
          <div key={item.title}>
            <p className="text-[13px] font-semibold text-gray-900">{item.title}</p>
            <p className="mt-0.5 text-[13px] text-gray-500">{item.body}</p>
          </div>
        ))}
      </div>
    </details>
  )
}
