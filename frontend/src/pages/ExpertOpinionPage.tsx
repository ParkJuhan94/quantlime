import { Link, useSearchParams } from 'react-router-dom'
import { getErrorMessage, isNotFoundStatus } from '../api/errors'
import { DateStepper } from '../components/common/DateStepper'
import { EmptyState } from '../components/common/EmptyState'
import { ErrorState } from '../components/common/ErrorState'
import { LoadingSpinner } from '../components/common/LoadingSpinner'
import { OpinionRow } from '../components/expertopinion/OpinionRow'
import { StanceLabel } from '../components/expertopinion/StanceLabel'
import { useExpertOpinionDayQuery } from '../hooks/queries/useExpertOpinion'
import { groupByStance, opinionTitle } from '../utils/expertOpinion'

const DISCLAIMER = '방송 내용을 요지로 줄여 옮긴 글이며 투자 추천이 아닙니다. 정확한 말은 원본 영상에서 확인해 주세요.'

/** 투자 방송에 나온 전문가들의 하루치 전망. 왼쪽에 그날의 종합, 오른쪽에 사람별 의견을 둔다. */
export function ExpertOpinionPage() {
  // 날짜를 주소에 두어 그날 화면을 공유하거나 뒤로 갈 수 있게 한다
  const [searchParams, setSearchParams] = useSearchParams()
  const dayQuery = useExpertOpinionDayQuery(searchParams.get('date') ?? undefined)
  const day = dayQuery.data

  if (dayQuery.isError) {
    if (!isNotFoundStatus(dayQuery.error)) {
      return <ErrorState message={getErrorMessage(dayQuery.error, '전문가 의견을 불러오지 못했습니다.')} />
    }
    return (
      <div className="text-center">
        <EmptyState message="이 날짜에는 정리한 의견이 없습니다." />
        <Link
          to="/opinions"
          className="mt-4 inline-block text-sm font-semibold text-gray-900 underline underline-offset-4"
        >
          최근 의견 보기
        </Link>
      </div>
    )
  }
  if (!day) return <LoadingSpinner />
  if (!day.date) return <EmptyState message="아직 정리한 의견이 없습니다." />

  const groups = groupByStance(day.opinions)
  const moveTo = (date: string | null) => date && setSearchParams({ date })

  return (
    <div className="@container mx-auto max-w-[1080px]">
      <div
        className={`grid items-start gap-x-12 gap-y-8 transition-opacity @min-[840px]:grid-cols-[320px_minmax(0,1fr)] ${
          dayQuery.isPlaceholderData ? 'opacity-60' : ''
        }`}
      >
        <aside className="grid gap-5 break-keep">
          <div>
            <p className="text-[13px] font-medium text-gray-600">전문가 의견</p>
            <h1 className="mt-1 text-balance text-[22px] font-bold leading-tight tracking-tight text-gray-900 md:text-[26px]">
              {opinionTitle(groups)}
            </h1>
          </div>
          <div className="flex">
            <DateStepper
              selectedDate={day.date}
              canGoPrev={day.previousDate !== null && !dayQuery.isPlaceholderData}
              canGoNext={day.nextDate !== null && !dayQuery.isPlaceholderData}
              onPrev={() => moveTo(day.previousDate)}
              onNext={() => moveTo(day.nextDate)}
            />
          </div>
          <ul className="divide-y divide-line border-y border-line">
            {groups.map((group) => (
              <li key={group.key} className="flex items-baseline gap-2 py-2.5 text-sm">
                <StanceLabel stance={group.key}>{group.label}</StanceLabel>
                <span className="whitespace-nowrap font-bold tabular-nums text-gray-900">{group.names.length}명</span>
                <span className="ml-auto text-right text-[13px] text-gray-600">{group.names.join(', ')}</span>
              </li>
            ))}
          </ul>
          {day.summaries.length > 0 && (
            <dl className="grid gap-4">
              {day.summaries.map((summary) => (
                <div key={summary.label}>
                  <dt className="text-xs font-bold text-gray-600">{summary.label}</dt>
                  <dd className="mt-0.5 text-sm font-semibold leading-relaxed text-gray-900">{summary.text}</dd>
                </div>
              ))}
            </dl>
          )}
          <p className="hidden text-xs leading-relaxed text-gray-600 @min-[840px]:block">{DISCLAIMER}</p>
        </aside>

        <ul className="@container divide-y divide-line border-t border-line pt-6 @min-[840px]:border-0 @min-[840px]:pt-0">
          {day.opinions.map((opinion) => (
            <OpinionRow key={`${opinion.name}-${opinion.headline}`} opinion={opinion} />
          ))}
        </ul>

        <p className="break-keep border-t border-line pt-5 text-xs leading-relaxed text-gray-600 @min-[840px]:hidden">
          {DISCLAIMER}
        </p>
      </div>
    </div>
  )
}
