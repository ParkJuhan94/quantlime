import { useState, type FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { fetchUserPayments, refundPayment } from '../../api/admin'
import { AdminPageHeader } from '../../components/admin/AdminPageHeader'
import { AdminActionCard } from '../../components/admin/AdminActionCard'
import { Toast } from '../../components/common/Toast'
import { queryKeys } from '../../hooks/queryKeys'
import type { AdminPayment, AdminRefundResult, AdminRefundable, AdminUserPayments } from '../../types/admin'
import { describeAdminError } from '../../utils/adminError'
import {
  REFUND_REASON_MAX_LENGTH,
  describeRefundError,
  parseRefundAmount,
  refundEndsSubscription,
  validateRefundForm,
} from '../../utils/adminRefund'

const INPUT_CLASS =
  'w-full rounded-lg border border-gray-200 px-3 py-2 text-sm text-gray-900 outline-none focus:border-gray-900'

const PENDING_REFUND_STATUS = '환불 요청'

function won(amount: number): string {
  return `${amount.toLocaleString()}원`
}

// 서버가 KST 기준 시간대 없는 문자열로 내려준다 - 변환 없이 날짜만 자른다
function day(value: string | null): string {
  return value ? value.slice(0, 10) : '-'
}

export function AdminPaymentPage() {
  const [emailInput, setEmailInput] = useState('')
  const [email, setEmail] = useState('')
  const [toast, setToast] = useState<string | null>(null)

  const query = useQuery({
    queryKey: queryKeys.adminUserPayments(email),
    queryFn: () => fetchUserPayments(email),
    enabled: email !== '',
  })

  function handleSearch(event: FormEvent) {
    event.preventDefault()
    const trimmed = emailInput.trim()
    if (trimmed === email) void query.refetch()
    else setEmail(trimmed)
  }

  function handleRefunded(result: AdminRefundResult) {
    setToast(
      `${won(result.amount)} 환불했어요${result.subscriptionEnded ? ' · 구독이 종료됐어요' : ' · 구독은 유지돼요'}`,
    )
    void query.refetch()
  }

  return (
    <div className="flex flex-col gap-4">
      <AdminPageHeader title="결제·환불">
        가입 이메일로 사용자를 찾아 이용 중인 구독의 현재 주기 결제를 환불합니다. 결제당 한 번만 환불할 수 있고, 금액
        기본값은 오늘 기준 일할액(남은 일수 비례, 오늘은 쓴 날로 계산, 원 단위 내림)이에요. 일할액 이상을 환불하면
        구독이 바로 끝나고, 그보다 적게(장애 보상 등) 환불하면 구독은 유지돼요.
      </AdminPageHeader>

      <form onSubmit={handleSearch} className="flex gap-2 rounded-2xl border border-gray-100 bg-white p-5">
        <input
          type="email"
          aria-label="가입 이메일"
          placeholder="가입 이메일(정확히 일치)"
          value={emailInput}
          onChange={(event) => setEmailInput(event.target.value)}
          className={INPUT_CLASS}
        />
        <button
          type="submit"
          disabled={emailInput.trim() === '' || query.isFetching}
          className="shrink-0 rounded-lg bg-primary px-4 py-2 text-sm font-semibold text-on-primary hover:bg-primary-hover disabled:cursor-not-allowed disabled:bg-gray-100 disabled:text-gray-400"
        >
          조회
        </button>
      </form>

      {query.isError && (
        <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
          {describeAdminError(query.error)}
        </p>
      )}
      {query.data && query.data.length === 0 && (
        <p className="text-sm text-gray-500">이 이메일로 가입한 사용자가 없어요.</p>
      )}
      {query.data?.map((user) => (
        <UserPayments key={user.userId} user={user} onRefunded={handleRefunded} />
      ))}

      {toast && <Toast message={toast} onDismiss={() => setToast(null)} />}
    </div>
  )
}

function UserPayments({
  user,
  onRefunded,
}: {
  user: AdminUserPayments
  onRefunded: (result: AdminRefundResult) => void
}) {
  const subscription = user.subscription
  const refundablePayment = user.refundable
    ? user.payments.find((payment) => payment.paymentId === user.refundable?.paymentId)
    : undefined

  return (
    <section className="flex flex-col gap-3 rounded-2xl border border-gray-100 bg-white p-5">
      <div>
        <h3 className="text-sm font-bold text-gray-900">
          {user.nickname} <span className="font-normal text-gray-500">· {user.email ?? '이메일 없음'}</span>
        </h3>
        <p className="text-xs text-gray-500">
          사용자 #{user.userId} · {user.provider}
          {subscription
            ? ` · ${subscription.planName} ${subscription.status} · ${subscription.currentPeriodStart} ~ ${subscription.currentPeriodEnd}${subscription.autoRenew ? '' : ' · 자동갱신 꺼짐'}`
            : ' · 구독 이력 없음'}
        </p>
      </div>

      {user.payments.length === 0 ? (
        <p className="text-sm text-gray-500">결제 내역이 없어요.</p>
      ) : (
        <ul className="flex flex-col divide-y divide-gray-100">
          {user.payments.map((payment) => (
            <PaymentRow key={payment.paymentId} payment={payment} />
          ))}
        </ul>
      )}

      {user.refundable && refundablePayment ? (
        <RefundForm
          key={refundablePayment.paymentId}
          refundable={user.refundable}
          payment={refundablePayment}
          onRefunded={onRefunded}
        />
      ) : (
        <p className="text-xs text-gray-400">지금 환불할 수 있는 결제가 없어요(구독이 끝났거나 이미 환불됐어요).</p>
      )}
    </section>
  )
}

function PaymentRow({ payment }: { payment: AdminPayment }) {
  const refund = payment.refund
  return (
    <li className="flex flex-col gap-0.5 py-2 text-sm">
      <div className="flex items-center justify-between gap-3">
        <span className="text-gray-700">
          {day(payment.approvedAt ?? payment.createdAt)} · {payment.renewal ? '갱신' : '최초'} · {payment.status}
        </span>
        <span className="font-medium text-gray-900">{won(payment.amount)}</span>
      </div>
      <p className="text-xs text-gray-400">
        주문 {payment.orderId}
        {payment.failReason && ` · 실패 사유: ${payment.failReason}`}
      </p>
      {refund && (
        <p className={`text-xs ${refund.status === '환불 실패' ? 'text-red-600' : 'text-gray-500'}`}>
          {refund.status} {won(refund.amount)} · {refund.reason}
          {refund.endsSubscription ? ' · 구독 종료' : ' · 구독 유지'}
          {refund.refundedAt && ` · ${day(refund.refundedAt)}`}
          {refund.failReason && ` · ${refund.failReason}`}
        </p>
      )}
    </li>
  )
}

function RefundForm({
  refundable,
  payment,
  onRefunded,
}: {
  refundable: AdminRefundable
  payment: AdminPayment
  onRefunded: (result: AdminRefundResult) => void
}) {
  // 결과를 모르는 지난 요청(환불 요청)이 있으면 같은 금액·사유로만 다시 보낼 수 있다(서버가 같은 멱등키로 확정)
  const pending = payment.refund?.status === PENDING_REFUND_STATUS ? payment.refund : null
  const [amountText, setAmountText] = useState(String(pending?.amount ?? refundable.proratedAmount))
  const [reason, setReason] = useState(pending?.reason ?? '')

  const amount = parseRefundAmount(amountText)
  const validationError = validateRefundForm(amountText, reason, refundable.paidAmount)
  const endsSubscription = amount !== null && refundEndsSubscription(amount, refundable.proratedAmount)
  const outcome = endsSubscription ? '구독이 즉시 종료돼요' : '구독은 유지돼요'

  return (
    <AdminActionCard
      title={pending ? '결과를 확인하지 못한 환불 다시 보내기' : '이 결제 환불'}
      description={
        pending
          ? '지난 환불 요청의 결과를 받지 못했어요. 같은 금액·사유로 다시 보내면 토스가 처음 결과를 돌려줘 이중 환불 없이 확정돼요.'
          : `결제 ${won(refundable.paidAmount)} · 오늘 기준 일할액 ${won(refundable.proratedAmount)}. 일할액 이상이면 구독이 즉시 종료돼요.`
      }
      buttonLabel="환불"
      tone="danger"
      disabled={validationError !== null}
      confirm={{
        title: `${amount === null ? '' : won(amount)} 환불할까요?`,
        description: `토스페이먼츠로 실제 카드 취소가 나가고 되돌릴 수 없어요. ${outcome}.`,
      }}
      describeError={describeRefundError}
      run={async () => {
        const result = await refundPayment(payment.paymentId, amount ?? 0, reason.trim())
        onRefunded(result)
        return result
      }}
      renderResult={(result: AdminRefundResult) => <p>{won(result.amount)} 환불 완료</p>}
    >
      <label className="flex flex-col gap-1 text-sm text-gray-700">
        환불 금액(원)
        <input
          inputMode="numeric"
          value={amountText}
          disabled={pending !== null}
          onChange={(event) => setAmountText(event.target.value)}
          className={INPUT_CLASS}
        />
      </label>
      <label className="flex flex-col gap-1 text-sm text-gray-700">
        환불 사유(토스에도 전달돼요)
        <textarea
          value={reason}
          maxLength={REFUND_REASON_MAX_LENGTH}
          disabled={pending !== null}
          onChange={(event) => setReason(event.target.value)}
          rows={2}
          className={INPUT_CLASS}
        />
      </label>
      <p className={`text-xs ${validationError ? 'text-red-600' : 'text-gray-500'}`}>
        {validationError ?? `이 금액이면 ${outcome}.`}
      </p>
    </AdminActionCard>
  )
}
