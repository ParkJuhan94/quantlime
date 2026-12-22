import { Link } from 'react-router-dom'
import { useTelegramDigestsQuery } from '../../hooks/queries/useTelegramFeed'
import { useVideoFeedQuery } from '../../hooks/queries/useVideoFeed'
import { rememberFeedDate } from '../../hooks/useDateSkipNavigation'
import { formatScoreDate } from '../../utils/scoreFormat'
import { STANCE_LABELS, STANCE_STYLES } from '../../utils/stanceStyle'
import { mergeStockContent } from '../../utils/stockContent'

const MAX_ITEMS = 3

// 이 종목이 언급된 텔레그램·유튜브 요약. 대부분의 종목은 최근 2주 안에 언급이 없어, 없으면 카드를 그리지 않는다.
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
    <section className="rounded-xl border border-gray-200 bg-white p-4">
      <h2 className="text-sm font-semibold text-gray-900">이 종목이 나온 콘텐츠</h2>
      <ul className="mt-2 divide-y divide-gray-100">
        {items.map((item) => (
          <li key={item.key}>
            <Link
              to={item.kind === 'telegram' ? '/telegram' : '/videos'}
              onClick={() => rememberFeedDate(item.kind, item.date)}
              className="flex items-start gap-3 py-3 transition hover:bg-gray-50"
            >
              <span className="min-w-0 flex-1">
                <span className="line-clamp-2 text-sm leading-relaxed text-gray-900">{item.text}</span>
                <span className="mt-1 block text-xs text-gray-500">
                  {formatScoreDate(item.date)} · {item.kind === 'telegram' ? '텔레그램' : '유튜브'} {item.channelName}
                </span>
              </span>
              {item.stance && (
                <span
                  className={`shrink-0 rounded-lg px-2 py-0.5 text-xs font-semibold ${STANCE_STYLES[item.stance] ?? 'bg-gray-100 text-gray-600'}`}
                >
                  {STANCE_LABELS[item.stance] ?? '언급'}
                </span>
              )}
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}
