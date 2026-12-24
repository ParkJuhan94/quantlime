import type { ExpertOpinion } from '../../types/expertOpinion'
import { formatVideoTime, videoUrlAt } from '../../utils/expertOpinion'
import { StanceLabel } from './StanceLabel'

/** 한 사람의 의견. 요지, 근거, 설명, 원본 영상 순서로 읽힌다. */
export function OpinionRow({ opinion }: { opinion: ExpertOpinion }) {
  return (
    <li className="grid gap-x-5 gap-y-2.5 py-6 first:pt-0 last:pb-0 @min-[560px]:grid-cols-[92px_minmax(0,1fr)]">
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1.5 @min-[560px]:flex-col @min-[560px]:items-start">
        <span className="font-bold text-gray-900">{opinion.name}</span>
        <StanceLabel stance={opinion.stance}>{opinion.stanceLabel}</StanceLabel>
      </div>

      <div className="min-w-0 break-keep">
        <h2 className="text-lg font-bold leading-snug text-gray-900">{opinion.headline}</h2>
        <p className="mt-2 text-sm font-semibold text-gray-900">
          <span className="mr-2 text-xs font-medium text-gray-600">{opinion.pointLabel}</span>
          {opinion.point}
        </p>
        {opinion.details.length > 0 && (
          <p className="mt-2 text-sm leading-relaxed text-gray-700">{opinion.details.join(' ')}</p>
        )}
        <div className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-xs text-gray-600">
          <span>{opinion.saidAt}</span>
          {opinion.sources.map((source) => (
            <span key={`${source.program}-${source.videoId}`} className="flex flex-wrap gap-x-2">
              <span className="font-semibold text-gray-700">{source.program}</span>
              {source.seconds.map((seconds) => (
                <a
                  key={seconds}
                  href={videoUrlAt(source.videoId, seconds)}
                  target="_blank"
                  rel="noopener noreferrer"
                  aria-label={`${source.program} 원본 영상 ${formatVideoTime(seconds)}부터 보기(새 창)`}
                  className="tabular-nums text-gray-700 underline decoration-gray-300 underline-offset-4 hover:decoration-gray-900"
                >
                  {formatVideoTime(seconds)}
                </a>
              ))}
            </span>
          ))}
        </div>
      </div>
    </li>
  )
}
