package com.quantlime.payment.service;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.common.exception.ValidationException;
import com.quantlime.common.lock.RedisLockService;
import com.quantlime.infra.tosspayments.dto.TossPaymentCancelResponse;
import com.quantlime.payment.domain.Payment;
import com.quantlime.payment.domain.PaymentStatus;
import com.quantlime.payment.domain.Refund;
import com.quantlime.payment.domain.RefundPolicy;
import com.quantlime.payment.domain.RefundStatus;
import com.quantlime.payment.dto.mapper.PaymentMapper;
import com.quantlime.payment.dto.response.AdminPaymentResponse;
import com.quantlime.payment.dto.response.AdminUserPaymentsResponse;
import com.quantlime.payment.dto.response.RefundResponse;
import com.quantlime.payment.dto.response.RefundableResponse;
import com.quantlime.payment.exception.PaymentErrorCode;
import com.quantlime.payment.implement.BillingProcessor;
import com.quantlime.payment.implement.PaymentNotifier;
import com.quantlime.payment.implement.PaymentReader;
import com.quantlime.payment.implement.RefundReader;
import com.quantlime.payment.implement.RefundRecorder;
import com.quantlime.payment.implement.RefundRecorder.RefundCommand;
import com.quantlime.payment.implement.RefundRecorder.RefundOutcome;
import com.quantlime.subscription.domain.Subscription;
import com.quantlime.subscription.domain.SubscriptionStatus;
import com.quantlime.subscription.dto.mapper.SubscriptionMapper;
import com.quantlime.subscription.implement.SubscriptionReader;
import com.quantlime.user.domain.User;
import com.quantlime.user.implement.UserReader;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 환불(2026-12-10). 정책은 {@link RefundPolicy}와 {@link RefundRecorder#prepare} 주석, 결정 경위는 학습계획
 * 9번 절에 있다.
 *
 * <p>흐름: 결제별 락 → REQUESTED 기록(커밋) → 토스 취소(트랜잭션 밖, 기록의 멱등키) → 결과 반영(커밋) → 알림.
 * 토스 응답에 따라 셋으로 갈린다.
 * <ul>
 *   <li>성공: 환불 DONE, 전액이면 결제 CANCELED, 일할액 이상이면 구독 EXPIRED</li>
 *   <li>4xx 거절(429 제외): 취소가 일어나지 않음이 확정 - FAILED로 남기고 다음 시도는 새 멱등키</li>
 *   <li>타임아웃·5xx·429: 취소됐는지 모름 - REQUESTED 그대로 두고, 같은 요청을 다시 보내면 같은 멱등키라 토스가 처음
 *       결과를 돌려줘 확정된다(이중 환불 없음). 토스 성공 뒤 DB 반영이 실패한 경우도 같은 경로로 복구된다</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundService {

    // 같은 결제에 대한 동시 클릭을 막는다. 토스 read 타임아웃(10초)보다 넉넉히 잡는다. 결제 흐름과 같이 Redis 장애면
    // fail-closed(환불도 막힘) - 락 없이 진행하면 uk_refund_payment가 마지막 안전망이지만 재시도 경로는 못 지킨다.
    private static final String REFUND_LOCK_KEY_PREFIX = "payment:refund-lock:";
    private static final Duration REFUND_LOCK_TTL = Duration.ofSeconds(30);

    private final UserReader userReader;
    private final SubscriptionReader subscriptionReader;
    private final PaymentReader paymentReader;
    private final RefundReader refundReader;
    private final RefundRecorder refundRecorder;
    private final BillingProcessor billingProcessor;
    private final PaymentNotifier paymentNotifier;
    private final RedisLockService redisLockService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<AdminUserPaymentsResponse> findUserPayments(String email) {
        return userReader.findAllByEmail(email.trim()).stream()
            .map(this::toUserPayments)
            .toList();
    }

    public RefundResponse refund(Long adminId, Long paymentId, int amount, String reason) {
        return redisLockService.runExclusively(REFUND_LOCK_KEY_PREFIX + paymentId, REFUND_LOCK_TTL,
                () -> refundExclusively(adminId, paymentId, amount, reason.trim()))
            .orElseThrow(() -> {
                log.warn("관리자 환불 중복 요청 차단(락 미획득): paymentId={}, adminId={}", paymentId, adminId);
                return new ValidationException(PaymentErrorCode.REFUND_IN_PROGRESS);
            });
    }

    private RefundResponse refundExclusively(Long adminId, Long paymentId, int amount, String reason) {
        RefundCommand command = refundRecorder.prepare(paymentId, amount, reason, adminId);
        TossPaymentCancelResponse response;
        try {
            response = billingProcessor.cancel(
                command.paymentKey(), command.reason(), command.amount(), command.idempotencyKey());
        } catch (ExternalApiException e) {
            if (billingProcessor.isBusinessDecline(e)) {
                refundRecorder.fail(command.refundId(), billingProcessor.describeFailure(e));
                throw new ValidationException(PaymentErrorCode.REFUND_REJECTED);
            }
            log.warn("관리자 환불 결과 미확정(REQUESTED 유지, 같은 요청으로 재시도 필요): refundId={}, paymentId={}, "
                + "error={}", command.refundId(), paymentId, e.getMessage());
            throw new ExternalApiException(PaymentErrorCode.REFUND_RESULT_UNKNOWN, e);
        }

        RefundOutcome outcome = refundRecorder.complete(command.refundId(), lastTransactionKey(response));
        notifyRefunded(outcome);
        return PaymentMapper.toRefundResponse(outcome.refundId(), outcome.paymentId(), outcome.amount(),
            outcome.proratedAmount(), outcome.fullRefund(), outcome.endsSubscription());
    }

    // 환불은 이미 끝났으므로 알림 실패로 관리자에게 오류를 보여주지 않는다(재시도하면 ALREADY_REFUNDED만 나온다)
    private void notifyRefunded(RefundOutcome outcome) {
        try {
            paymentNotifier.notifyRefunded(outcome.userId(), outcome.amount(), outcome.endsSubscription());
        } catch (RuntimeException e) {
            log.warn("환불 알림 발송 실패(환불은 완료): refundId={}, userId={}, error={}",
                outcome.refundId(), outcome.userId(), e.getMessage());
        }
    }

    private AdminUserPaymentsResponse toUserPayments(User user) {
        Optional<Subscription> subscription = subscriptionReader.findByUserId(user.getId());
        List<Payment> payments = paymentReader.getHistory(user.getId());
        Map<Long, Refund> refunds = refundReader.findAllByPaymentIds(payments.stream().map(Payment::getId).toList());
        List<AdminPaymentResponse> paymentResponses = payments.stream()
            .map(payment -> PaymentMapper.toAdminPaymentResponse(payment, refunds.get(payment.getId())))
            .toList();
        return new AdminUserPaymentsResponse(
            user.getId(),
            user.getEmail(),
            user.getNickname(),
            user.getProvider().name(),
            subscription.map(SubscriptionMapper::toSubscriptionResponse).orElse(null),
            paymentResponses,
            subscription.map(this::findRefundable).orElse(null));
    }

    // 지금 환불할 수 있는 결제 - RefundRecorder.prepare의 검증과 같은 조건(이용 중 구독의 현재 주기 결제, 아직 환불 전).
    // 결과 미확정(REQUESTED) 환불이 있는 결제는 같은 요청으로 다시 보내야 하므로 포함하고, 화면이 refund.status로 안내한다.
    private @Nullable RefundableResponse findRefundable(Subscription subscription) {
        if (subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            return null;
        }
        return paymentReader.findLatestSettled(subscription.getId())
            .filter(payment -> payment.getStatus() == PaymentStatus.DONE && payment.getTossPaymentKey() != null)
            .filter(payment -> refundReader.findByPaymentId(payment.getId())
                .map(refund -> refund.getStatus() != RefundStatus.DONE)
                .orElse(true))
            .map(payment -> new RefundableResponse(payment.getId(), payment.getAmount(),
                RefundPolicy.proratedAmount(payment.getAmount(), subscription.getCurrentPeriodStart(),
                    subscription.getCurrentPeriodEnd(), LocalDate.now(clock))))
            .orElse(null);
    }

    private static @Nullable String lastTransactionKey(TossPaymentCancelResponse response) {
        List<TossPaymentCancelResponse.Cancel> cancels = response.cancels();
        if (cancels == null || cancels.isEmpty()) {
            return null;
        }
        return cancels.get(cancels.size() - 1).transactionKey();
    }
}
