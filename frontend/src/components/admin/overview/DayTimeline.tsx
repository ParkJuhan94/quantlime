import {
  clockText,
  DAY_EVENT_STATE_LABELS,
  type DayEvent,
  type DayEventState,
  type DayLane,
} from '../../../utils/adminOverview'

const AXIS_START = 7 * 60 + 30
const AXIS_END = 21 * 60
// 운영 서버가 켜져 있는 시간(EC2 예약 시작·중지)
const SERVER_ON = 7 * 60 + 40
const SERVER_OFF = 20 * 60 + 30
const HOURS = [9, 11, 13, 15, 17, 19]
// 오른쪽 끝에 가까운 일정은 글자가 서버 종료 구간이나 카드 밖으로 넘어가지 않게 점 왼쪽으로 붙인다
const LABEL_END_FROM = 20 * 60

const DOT_CLASSES: Record<DayEventState, string> = {
  done: 'bg-green-600',
  running: 'bg-gray-900',
  failed: 'bg-red-600',
  planned: 'border-2 border-gray-400 bg-white',
  unrecorded: 'bg-gray-300',
  unknown: 'border-2 border-dashed border-gray-400 bg-white',
}

// 범례에 늘 보이는 상태. 나머지(실행 중, 실패, 확인 못 함)는 오늘 시간표에 있을 때만 더한다
const BASE_LEGEND: DayEventState[] = ['done', 'planned', 'unrecorded']
const EXTRA_LEGEND: DayEventState[] = ['running', 'failed', 'unknown']

function position(minutes: number): string {
  const clamped = Math.min(AXIS_END, Math.max(AXIS_START, minutes))
  return `${((clamped - AXIS_START) / (AXIS_END - AXIS_START)) * 100}%`
}

function Dot({ state, className = 'w-2.5' }: { state: DayEventState; className?: string }) {
  return <span className={`h-2.5 shrink-0 rounded-full ${DOT_CLASSES[state]} ${className}`} />
}

function TimelineEvent({ event, above }: { event: DayEvent; above: boolean }) {
  const left = position(event.at)
  const hasBar = event.to !== undefined && event.to > event.at
  const align = event.at >= LABEL_END_FROM ? '-translate-x-full' : hasBar ? '' : '-translate-x-1/2'
  return (
    <>
      <span
        title={`${clockText(event.at)} ${event.label} · ${DAY_EVENT_STATE_LABELS[event.state]}`}
        className={`absolute top-1/2 h-3 min-w-3 -translate-y-1/2 rounded-full ${DOT_CLASSES[event.state]} ${hasBar ? '' : '-translate-x-1/2'}`}
        style={{ left, width: hasBar ? `calc(${position(event.to ?? event.at)} - ${left})` : undefined }}
      />
      <span
        className={`absolute whitespace-nowrap bg-white text-xs ${event.state === 'failed' ? 'font-semibold text-red-700' : 'text-gray-600'} ${above ? 'top-1' : 'bottom-1'} ${align}`}
        style={{ left }}
      >
        {event.label}
      </span>
    </>
  )
}

// 이웃한 일정의 글자가 겹칠 만큼 가까우면 앞쪽 글자를 점 위로 올린다
function isCrowded(events: DayEvent[], index: number): boolean {
  const next = events[index + 1]
  return next !== undefined && next.at - events[index].at < 90
}

export function DayTimeline({ lanes, nowMinutes }: { lanes: DayLane[]; nowMinutes: number }) {
  const legend = [
    ...BASE_LEGEND,
    ...EXTRA_LEGEND.filter((state) => lanes.some(({ events }) => events.some((event) => event.state === state))),
  ]
  const showNow = nowMinutes >= AXIS_START && nowMinutes <= AXIS_END
  return (
    <section className="rounded-2xl border border-gray-100 bg-white p-5">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-sm font-bold text-gray-900">오늘 하루</h2>
        <div aria-hidden="true" className="hidden gap-4 text-xs text-gray-600 md:flex">
          {legend.map((state) => (
            <span key={state} className="flex items-center gap-1.5">
              <Dot state={state} />
              {DAY_EVENT_STATE_LABELS[state]}
            </span>
          ))}
        </div>
      </div>

      {/* 그림은 넓은 화면에서만 보이고, 같은 내용을 아래 목록이 화면 낭독기와 좁은 화면에 전한다 */}
      <div aria-hidden="true" className="hidden md:flex">
        <div className="w-44 shrink-0 pt-6 pr-3">
          {lanes.map((lane) => (
            <div key={lane.title} className="flex h-16 flex-col justify-center border-t border-gray-100">
              <p className="text-sm font-semibold text-gray-900">{lane.title}</p>
              <p className="text-xs leading-tight text-gray-500">{lane.summary}</p>
            </div>
          ))}
        </div>
        <div className="relative min-w-0 flex-1">
          <div className="relative h-6 text-xs tabular-nums text-gray-500">
            {HOURS.filter((hour) => !showNow || Math.abs(hour * 60 - nowMinutes) > 45).map((hour) => (
              <span key={hour} className="absolute -translate-x-1/2" style={{ left: position(hour * 60) }}>
                {hour}시
              </span>
            ))}
            {showNow && (
              <span
                className="absolute -translate-x-1/2 rounded-md bg-gray-900 px-1.5 font-semibold text-white"
                style={{ left: position(nowMinutes) }}
              >
                {clockText(nowMinutes)}
              </span>
            )}
          </div>
          <div className="absolute bottom-0 left-0 top-6 bg-gray-100" style={{ width: position(SERVER_ON) }} />
          <div className="absolute bottom-0 right-0 top-6 bg-gray-100" style={{ left: position(SERVER_OFF) }} />
          {showNow && (
            <div className="absolute bottom-0 top-6 w-px bg-gray-900" style={{ left: position(nowMinutes) }} />
          )}
          {lanes.map((lane) => (
            <div key={lane.title} className="relative h-16 border-t border-gray-100">
              {lane.events.map((event, index) => (
                <TimelineEvent key={`${event.at}-${event.label}`} event={event} above={isCrowded(lane.events, index)} />
              ))}
            </div>
          ))}
        </div>
      </div>

      <ul className="flex flex-col gap-4 md:sr-only">
        {lanes.map((lane) => (
          <li key={lane.title}>
            <p className="text-sm font-semibold text-gray-900">{lane.title}</p>
            <p className="text-xs text-gray-500">{lane.summary}</p>
            <ul className="mt-1.5 flex flex-col gap-1">
              {lane.events.map((event) => (
                <li key={`${event.at}-${event.label}`} className="flex items-center gap-2 text-xs text-gray-700">
                  <span className="w-10 shrink-0 tabular-nums text-gray-500">{clockText(event.at)}</span>
                  <Dot state={event.state} />
                  <span className="min-w-0 flex-1">{event.label}</span>
                  <span className="shrink-0 text-gray-500">{DAY_EVENT_STATE_LABELS[event.state]}</span>
                </li>
              ))}
              {lane.events.length === 0 && <li className="text-xs text-gray-500">오늘 일정 없음</li>}
            </ul>
          </li>
        ))}
      </ul>

      <p className="mt-3 hidden text-xs text-gray-500 md:block">
        양 끝의 회색 구간은 운영 서버가 꺼져 있는 시간이에요({clockText(SERVER_OFF)}~{clockText(SERVER_ON)}).
      </p>
    </section>
  )
}
