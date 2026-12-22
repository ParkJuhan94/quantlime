import { STANCE_STYLES } from '../../utils/stanceStyle'

export interface TickerChipData {
  tickerCode: string
  tickerName: string | null
  stance: string
  confidence: number
}

// VideoFeedTickerChip(유튜브 요약)에서 이름을 일반화해 추출(Phase 8
// P7-F1) - 텔레그램 요약 피드 태깅 종목 칩도 이걸 그대로 쓴다. ticker
// 타입을 videoFeed 도메인 타입에 직접 결합하지 않고 이 파일에서 구조만
// 정의한다(텔레그램 쪽 타입도 동일 구조라 별도 변환 없이 그대로 넘김).
export function TickerChip({ ticker }: { ticker: TickerChipData }) {
  const style = STANCE_STYLES[ticker.stance] ?? 'bg-gray-100 text-gray-600'
  return (
    <span className={`rounded-lg px-2 py-0.5 text-xs font-semibold ${style}`}>
      {ticker.tickerName ?? ticker.tickerCode}
      {/* AI 태깅 신뢰도(0~1 소수, backend VideoTicker/TelegramDigestTicker.confidence 참고) -
          퍼센트로 환산해 칩 안에 작게 덧붙인다(별도 배지로 분리하지 않음). */}
      <span className="ml-1 font-normal opacity-70">{Math.round(ticker.confidence * 100)}%</span>
    </span>
  )
}
