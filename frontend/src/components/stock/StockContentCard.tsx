import { Link } from 'react-router-dom'
import { useTelegramDigestsQuery } from '../../hooks/queries/useTelegramFeed'
import { useVideoFeedQuery } from '../../hooks/queries/useVideoFeed'
import { rememberFeedDate } from '../../hooks/useDateSkipNavigation'
import { formatScoreDate } from '../../utils/scoreFormat'
import { STANCE_LABELS } from '../../utils/stanceStyle'
import { mergeStockContent } from '../../utils/stockContent'

const MAX_ITEMS = 3

// 이 종목이 언급된 텔레그램·유튜브 요약. 대부분의 종목은 최근 2주 안에 언급이 없어, 없으면 그리지 않는다.
export function StockContentCard({ stockCode }: { stockCode: string }) {
  const digestsQuery = useTelegramDigestsQuery(stockCode)
  const videosQuery = useVideoFeedQuery(stockCode)
  const items = mergeStockContent(
    stockCode,
    digestsQuery.data?.content ?? [],
    videosQuery.data?.content ?? [],
    MAX_ITEMS,
  )
  if (items.length === 0) return null

  return (
    <section className="@container">
      <h2 className="text-[17px] font-bold leading-snug tracking-tight text-gray-900">이 종목이 나온 콘텐츠</h2>
      <ul className="mt-1.5 divide-y divide-line">
        {items.map((item) => (
          <li key={item.key}>
            <Link
              to={item.kind === 'telegram' ? '/telegram' : '/videos'}
              onClick={() => rememberFeedDate(item.kind, item.date)}
              className="group flex flex-col gap-1 py-3 @min-[560px]:flex-row @min-[560px]:items-baseline @min-[560px]:gap-4"
            >
              <span className="hidden w-16 shrink-0 text-[13px] tabular-nums text-gray-600 @min-[560px]:block">
                {formatScoreDate(item.date)}
              </span>
              <span className="line-clamp-2 min-w-0 flex-1 text-[15px] font-medium leading-relaxed text-gray-900 underline-offset-4 group-hover:underline @min-[560px]:line-clamp-1">
                {item.text}
              </span>
              <span className="text-[13px] text-gray-600 @min-[560px]:shrink-0">
                <span className="@min-[560px]:hidden">{formatScoreDate(item.date)}, </span>
                {item.kind === 'telegram' ? '텔레그램' : '유튜브'} {item.channelName}
                {item.stance && `, ${STANCE_LABELS[item.stance] ?? '언급'}`}
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}
