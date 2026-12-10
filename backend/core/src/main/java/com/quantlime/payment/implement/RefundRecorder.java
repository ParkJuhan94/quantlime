package com.quantlime.payment.implement;

import com.quantlime.common.exception.ValidationException;
import com.quantlime.payment.domain.Payment;
import com.quantlime.payment.domain.PaymentStatus;
import com.quantlime.payment.domain.Refund;
import com.quantlime.payment.domain.RefundPolicy;
import com.quantlime.payment.domain.RefundStatus;
import com.quantlime.payment.exception.PaymentErrorCode;
import com.quantlime.payment.repository.RefundRepository;
import com.quantlime.subscription.domain.Subscription;
import com.quantlime.subscription.domain.SubscriptionStatus;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 환불의 DB 쪽 단계(요청 기록 → 완료/실패 반영)를 트랜잭션 단위로 감싼다(2026-12-10). 토스 취소 호출은
 * 롤백할 수 없어 트랜잭션 밖({@code RefundService})에서 하고, 그 앞뒤의 기록만 여기서 각각 커밋한다 - 같은
 * 클래스에서 {@code @Transactional} 메서드를 this로 부르면 프록시를 안 거치므로 서비스와 다른 빈으로 둔다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundRecorder {

    private final PaymentReader paymentReader;
    private final RefundRepository refundRepository;
    private final Clock clock;

    /**
     * 환불을 REQUESTED로 기록하고 토스에 보낼 값을 돌려준다.
     *
     * <ul>
     *   <li>대상은 ACTIVE 구독의 "현재 주기 결제"(실패를 뺀 가장 최근 결제)이고 DONE이어야 한다</li>
     *   <li>이미 DONE인 환불이 있으면 거절(결제당 1회)</li>
     *   <li>REQUESTED가 남아 있으면(지난 호출이 결과를 못 받음) 새로 만들지 않고 같은 멱등키로 다시 보낸다 - 금액·사유가
     *       다르면 다른 요청이므로 거절한다(토스는 같은 키에 다른 본문이면 오류를 낸다)</li>
     *   <li>FAILED면(토스가 거절해 취소가 일어나지 않음) 새 멱등키로 다시 쓴다</li>
     * </ul>
     */
    @Transactional
    public RefundCommand prepare(Long paymentId, int amount, String reason, Long adminId) {
        Payment payment = paymentReader.getById(paymentId);
        validateRefundable(payment);
        if (amount <= 0 || amount > payment.getAmount()) {
            throw new ValidationException(PaymentErrorCode.INVALID_REFUND_AMOUNT);
        }

        Optional<Refund> existing = refundRepository.findByPayment_Id(paymentId);
        if (existing.isPresent()) {
            return resume(existing.get(), payment, amount, reason, adminId);
        }
        int prorated = proratedAmount(payment);
        Refund refund = refundRepository.save(Refund.request(payment, amount, prorated, reason, adminId));
        log.info("관리자 환불 요청 기록: refundId={}, paymentId={}, amount={}, proratedAmount={}, adminId={}",
            refund.getId(), paymentId, amount, prorated, adminId);
        return RefundCommand.from(refund);
    }

    /** 토스 취소가 성공했다 - 환불 완료, 전액이면 결제 CANCELED, 남은 기간을 전부 돌려줬으면 구독 종료. */
    @Transactional
    public RefundOutcome complete(Long refundId, @Nullable String tossTransactionKey) {
        Refund refund = getRefund(refundId);
        if (refund.getStatus() == RefundStatus.DONE) {
            return RefundOutcome.from(refund);
        }
        refund.complete(tossTransactionKey);
        Payment payment = refund.getPayment();
        if (refund.isFullRefund()) {
            payment.cancel();
        }
        if (refund.isEndsSubscription()) {
            payment.getSubscription().expire();
        }
        log.info("관리자 환불 완료: refundId={}, paymentId={}, amount={}, fullRefund={}, endsSubscription={}",
            refundId, payment.getId(), refund.getAmount(), refund.isFullRefund(), refund.isEndsSubscription());
        return RefundOutcome.from(refund);
    }

    /** 토스가 환불을 거절했다(취소가 일어나지 않음이 확정) - 다음 시도는 새 멱등키를 쓴다. */
    @Transactional
    public void fail(Long refundId, @Nullable String failReason) {
        Refund refund = getRefund(refundId);
        refund.fail(failReason);
        log.warn("관리자 환불 거절됨: refundId={}, paymentId={}, reason={}",
            refundId, refund.getPayment().getId(), failReason);
    }

    private RefundCommand resume(Refund refund, Payment payment, int amount, String reason, Long adminId) {
        switch (refund.getStatus()) {
            case DONE -> throw new ValidationException(PaymentErrorCode.ALREADY_REFUNDED);
            case REQUESTED -> {
                if (refund.getAmount() != amount || !Objects.equals(refund.getReason(), reason)) {
                    throw new ValidationException(PaymentErrorCode.REFUND_PENDING_MISMATCH);
                }
                log.info("결과 미확정 환불 재시도(같은 멱등키): refundId={}, paymentId={}", refund.getId(), payment.getId());
            }
            case FAILED -> {
                refund.retryAfterFailure(amount, proratedAmount(payment), reason, adminId);
                log.info("거절된 환불 재요청(새 멱등키): refundId={}, paymentId={}, amount={}",
                    refund.getId(), payment.getId(), amount);
            }
        }
        return RefundCommand.from(refund);
    }

    private void validateRefundable(Payment payment) {
        Subscription subscription = payment.getSubscription();
        boolean currentPayment = paymentReader.findLatestSettled(subscription.getId())
            .map(latest -> latest.getId().equals(payment.getId()))
            .orElse(false);
        if (payment.getStatus() == PaymentStatus.CANCELED) {
            throw new ValidationException(PaymentErrorCode.ALREADY_REFUNDED);
        }
        if (payment.getStatus() != PaymentStatus.DONE || payment.getTossPaymentKey() == null
            || subscription.getStatus() != SubscriptionStatus.ACTIVE || !currentPayment) {
            throw new ValidationException(PaymentErrorCode.REFUND_NOT_ALLOWED);
        }
    }

    private int proratedAmount(Payment payment) {
        Subscription subscription = payment.getSubscription();
        return RefundPolicy.proratedAmount(payment.getAmount(), subscription.getCurrentPeriodStart(),
            subscription.getCurrentPeriodEnd(), LocalDate.now(clock));
    }

    private Refund getRefund(Long refundId) {
        return refundRepository.findById(refundId)
            .orElseThrow(() -> new ValidationException(PaymentErrorCode.REFUND_NOT_FOUND));
    }

    /** 토스 취소 호출에 필요한 값(트랜잭션 밖에서 쓰므로 엔티티 대신 값으로 넘긴다). */
    public record RefundCommand(Long refundId, String paymentKey, String idempotencyKey, int amount, String reason) {

        static RefundCommand from(Refund refund) {
            return new RefundCommand(refund.getId(), refund.getPayment().getTossPaymentKey(),
                refund.getIdempotencyKey(), refund.getAmount(), refund.getReason());
        }
    }

    public record RefundOutcome(Long refundId, Long paymentId, Long userId, int amount, int proratedAmount,
                                boolean fullRefund, boolean endsSubscription) {

        static RefundOutcome from(Refund refund) {
            Payment payment = refund.getPayment();
            return new RefundOutcome(refund.getId(), payment.getId(), payment.getUser().getId(), refund.getAmount(),
                refund.getProratedAmount(), refund.isFullRefund(), refund.isEndsSubscription());
        }
    }
}
