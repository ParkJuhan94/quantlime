import type { AdminContentStatus, AdminScoreStatus } from '../../../types/admin'
import { coverageText, type Area } from '../../../utils/adminOverview'

interface MeterProps {
  label: string
  value: string
  ratio: number
  tone?: 'default' | 'warn'
}

function Meter({ label, value, ratio, tone = 'default' }: MeterProps) {
  return (
    <div className="flex items-center gap-3 text-xs text-gray-600">
      <span className="w-28 shrink-0">{label}</span>
      <div aria-hidden="true" className="h-2 flex-1 overflow-hidden rounded-full bg-gray-100">
        <div
          className={`h-full rounded-full ${tone === 'warn' ? 'bg-amber-500' : 'bg-green-600'}`}
          style={{ width: `${Math.min(1, ratio) * 100}%` }}
        />
      </div>
      <span className="w-14 text-right tabular-nums">{value}</span>
    </div>
  )
}

function Pending({ area, name }: { area: Area<unknown>; name: string }) {
  return (
    <p className="text-xs text-gray-500">
      {area.state === 'error' ? `${name} 값을 불러오지 못했어요` : `${name} 값을 불러오고 있어요`}
    </p>
  )
}

export function CoverageCard({
  scores,
  contents,
}: {
  scores: Area<AdminScoreStatus>
  contents: Area<AdminContentStatus>
}) {
  return (
    <section className="rounded-2xl border border-gray-100 bg-white p-5 lg:col-span-2">
      <h2 className="mb-4 text-sm font-bold text-gray-900">점수 채움 비율과 호출 한도</h2>
      <div className="flex flex-col gap-3">
        {scores.state === 'ready' ? (
          scores.data.groups
            .flatMap(({ markets }) => markets)
            .filter(({ targetStocks }) => targetStocks > 0)
            .map(({ market, scoredStocks, targetStocks }) => (
              <Meter
                key={market}
                label={market}
                value={coverageText(scoredStocks, targetStocks)}
                ratio={scoredStocks / targetStocks}
                tone={scoredStocks / targetStocks < 0.9 ? 'warn' : 'default'}
              />
            ))
        ) : (
          <Pending area={scores} name="점수 채움 비율" />
        )}
        {contents.state === 'ready' ? (
          <Meter
            label="Gemini 오늘 호출"
            value={`${contents.data.gemini.used}/${contents.data.gemini.budget}회`}
            ratio={contents.data.gemini.budget === 0 ? 0 : contents.data.gemini.used / contents.data.gemini.budget}
            tone={contents.data.gemini.used >= contents.data.gemini.budget ? 'warn' : 'default'}
          />
        ) : (
          <Pending area={contents} name="Gemini 호출" />
        )}
      </div>
    </section>
  )
}
