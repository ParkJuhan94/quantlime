import type { FeedReportReason } from './feed'

// 대상 하나에 쌓인 신고의 사유별 건수 - 서버가 건수 많은 순으로 정렬해 준다
export interface AdminReportReasonCount {
  reason: FeedReportReason
  label: string
  count: number
}

export interface AdminFeedPost {
  id: number
  nickname: string
  category: string
  title: string
  imageUrl: string | null
  reportCount: number
  reasons: AdminReportReasonCount[]
  createdAt: string
}

export interface AdminFeedComment {
  id: number
  postId: number
  nickname: string
  content: string
  reportCount: number
  reasons: AdminReportReasonCount[]
  createdAt: string
}

// 영상·텔레그램 수집 관리에서 쓰는 채널 요약(백엔드 응답의 필요한 필드만)
export interface AdminChannel {
  channelId: number
  name: string
  enabled: boolean
  priority: number
  lastCollectedAt: string | null
  // 영상 채널에만 있다(텔레그램은 없음)
  medianVelocity?: number | null
}

// 아직 요약까지 끝나지 않은 영상. status는 백엔드 VideoStatus 이름이다
export interface AdminBacklogVideo {
  videoId: number
  externalVideoId: string
  title: string
  channelName: string
  status: 'SELECTED' | 'TRANSCRIBED' | 'FAILED'
  failReason: string | null
  collectedAt: string
  // 24시간 넘게 자막을 기다리는 영상(메뉴 건수와 같은 기준)
  overdue: boolean
}

export interface CollectResult {
  channelName: string
  discoveredCount: number
  success: boolean
  errorMessage: string | null
}

export interface TelegramRetentionResult {
  deletedPostCount: number
  deletedDigestCount: number
}

export type BacktestMarket = 'KOSPI' | 'KOSDAQ' | 'NASDAQ' | 'NYSE'

export interface CrossSectionalParams {
  market?: BacktestMarket
  scoreVersion: string
  nullTest: boolean
  nullRepeats: number
}

export type PriceRepairMarket = 'domestic' | 'overseas' | 'all'

export interface PriceJumpReport {
  stockCode: string
  tradeDate: string
  previousTradeDate: string
  previousClose: number
  close: number
  ratio: number
}

// ---- 배치 실행 이력(Spring Batch Job) ----

export interface BatchStep {
  name: string
  status: string
  readCount: number
  writeCount: number
  skipCount: number
  commitCount: number
}

// 시각은 서버(KST) 기준 시간대 없는 문자열이다 - utils/batchExecution.ts가 변환 없이 분해해서 보여준다.
// 목록 응답은 steps가 비어 있고, 단건 조회에만 Step 상세가 들어 있다.
export interface BatchExecution {
  executionId: number
  // 이어서 실행한 실행들은 같은 jobInstanceId를 가진다
  jobInstanceId: number
  jobName: string
  status: string
  exitCode: string
  exitDescription: string | null
  createTime: string | null
  startTime: string | null
  endTime: string | null
  steps: BatchStep[]
}

// ---- 결제·환불(관리자 환불, 2026-12-10) ----
// status 값은 백엔드 enum의 한글 라벨이다(PaymentStatus·RefundStatus·SubscriptionStatus label).

export interface AdminRefundDetail {
  refundId: number
  amount: number
  proratedAmount: number
  // '환불 요청'(결과 미확정) | '환불 완료' | '환불 실패'
  status: string
  reason: string
  endsSubscription: boolean
  requestedByAdminId: number
  failReason: string | null
  refundedAt: string | null
  requestedAt: string
}

export interface AdminPayment {
  paymentId: number
  orderId: string
  amount: number
  status: string
  renewal: boolean
  failReason: string | null
  approvedAt: string | null
  createdAt: string
  refund: AdminRefundDetail | null
}

export interface AdminRefundable {
  paymentId: number
  paidAmount: number
  proratedAmount: number
}

export interface AdminUserPayments {
  userId: number
  email: string | null
  nickname: string
  provider: string
  subscription: {
    planName: string
    status: string
    currentPeriodStart: string
    currentPeriodEnd: string
    autoRenew: boolean
  } | null
  payments: AdminPayment[]
  // null이면 지금 환불할 결제가 없다(구독이 끝났거나 이미 환불됨)
  refundable: AdminRefundable | null
}

export interface AdminRefundResult {
  refundId: number
  paymentId: number
  amount: number
  proratedAmount: number
  fullRefund: boolean
  subscriptionEnded: boolean
}

// ---- 운영 상태(2026-12-23) - 날짜와 시각은 모두 시간대 없는 한국 시간 문자열이다 ----

export interface AdminScoreGroup {
  group: 'DOMESTIC' | 'OVERSEAS'
  latestDate: string | null
  // null이면 장 달력을 못 받아 지연 여부를 알 수 없다
  expectedDate: string | null
  overdue: boolean
  normalizedStocks: number
  markets: { market: string; scoredStocks: number; targetStocks: number }[]
}

export interface AdminScoreStatus {
  groups: AdminScoreGroup[]
  flowLatestTradeDate: string | null
}

export interface AdminContentStatus {
  video: {
    waitingTranscript: number
    overdueTranscript: number
    waitingSummary: number
    failed: number
    lastCollectedAt: string | null
  }
  telegram: {
    enabledChannels: number
    digestedChannels: number
    lastDigestAt: string | null
    lastCollectedAt: string | null
  }
  gemini: { used: number; budget: number }
}

export interface AdminCommunityStatus {
  hiddenPosts: number
  hiddenComments: number
  unresolvedRefunds: number
  lastRankingNotifiedAt: string | null
}
