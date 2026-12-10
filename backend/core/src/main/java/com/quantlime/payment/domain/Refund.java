package com.quantlime.payment.domain;

import static jakarta.persistence.ConstraintMode.NO_CONSTRAINT;
import static lombok.AccessLevel.PROTECTED;

import com.quantlime.common.config.ClockConfig;
import com.quantlime.common.domain.TimeBaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

/**
 * 관리자 환불 1건(2026-12-10). 결제당 환불은 한 번이라 {@code payment_id}가 유니크다 - 동시 요청이 락을 지나쳐도
 * 마지막 안전망이 된다. 토스를 부르기 전에 REQUESTED로 먼저 저장하고 그 {@code idempotencyKey}로 토스를 부른다.
 *
 * <p>환불액의 원본은 이 테이블이다. {@code payment.status}는 MySQL 네이티브 ENUM이라 값을 늘리면 운영에 수동
 * ALTER가 필요해, 부분 환불은 결제를 DONE 그대로 두고 전액 환불만 기존 CANCELED로 바꾼다. 같은 이유로 이 테이블의
 * {@code status}는 처음부터 varchar로 고정한다(Notification.type과 같은 판단).
 */
@Entity
@Table(name = "refund", uniqueConstraints = {
    @UniqueConstraint(name = "uk_refund_payment", columnNames = "payment_id"),
    @UniqueConstraint(name = "uk_refund_idempotency_key", columnNames = "idempotency_key")})
@Getter
@NoArgsConstructor(access = PROTECTED)
public class Refund extends TimeBaseEntity {

    private static final int MAX_REASON_LENGTH = 200;
    private static final int MAX_FAIL_REASON_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "refund_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", nullable = false,
        foreignKey = @ForeignKey(NO_CONSTRAINT))
    private Payment payment;

    @Column(name = "amount", nullable = false)
    private int amount;

    // 요청 시점의 일할액 - 재시도가 다음 날 일어나도 처음 판단(구독 종료 여부)을 그대로 쓰고, 나중에 "왜 이 금액이었나"를 본다
    @Column(name = "prorated_amount", nullable = false)
    private int proratedAmount;

    @Column(name = "ends_subscription", nullable = false)
    private boolean endsSubscription;

    @Column(name = "reason", nullable = false, length = MAX_REASON_LENGTH)
    private String reason;

    @Column(name = "requested_by_admin_id", nullable = false)
    private Long requestedByAdminId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "varchar(20)")
    private RefundStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "toss_transaction_key", length = 64)
    private String tossTransactionKey;

    @Column(name = "fail_reason", length = MAX_FAIL_REASON_LENGTH)
    private String failReason;

    @Column(name = "refunded_at")
    private LocalDateTime refundedAt;

    @Builder
    private Refund(Payment payment, int amount, int proratedAmount, String reason, Long requestedByAdminId) {
        validateRequest(payment, amount, reason, requestedByAdminId);
        this.payment = payment;
        this.status = RefundStatus.REQUESTED;
        this.idempotencyKey = newIdempotencyKey();
        applyRequest(amount, proratedAmount, reason, requestedByAdminId);
    }

    public static Refund request(Payment payment, int amount, int proratedAmount, String reason,
                                 Long requestedByAdminId) {
        return Refund.builder()
            .payment(payment)
            .amount(amount)
            .proratedAmount(proratedAmount)
            .reason(reason)
            .requestedByAdminId(requestedByAdminId)
            .build();
    }

    /**
     * 토스가 거절한(FAILED) 환불을 새 요청으로 다시 쓴다. 거절은 취소가 일어나지 않았다는 확정 결과라 새 멱등키를
     * 쓴다 - 같은 키로 다시 보내면 토스가 처음의 거절 응답을 그대로 돌려줄 수 있다.
     */
    public void retryAfterFailure(int amount, int proratedAmount, String reason, Long requestedByAdminId) {
        Assert.state(status == RefundStatus.FAILED, "실패한 환불만 새 요청으로 다시 쓸 수 있습니다.");
        validateRequest(payment, amount, reason, requestedByAdminId);
        this.status = RefundStatus.REQUESTED;
        this.idempotencyKey = newIdempotencyKey();
        this.failReason = null;
        applyRequest(amount, proratedAmount, reason, requestedByAdminId);
    }

    public void complete(@Nullable String tossTransactionKey) {
        Assert.state(status == RefundStatus.REQUESTED, "요청 상태의 환불만 완료할 수 있습니다.");
        this.status = RefundStatus.DONE;
        this.tossTransactionKey = tossTransactionKey;
        this.refundedAt = LocalDateTime.now(ClockConfig.KST);
    }

    public void fail(@Nullable String failReason) {
        Assert.state(status == RefundStatus.REQUESTED, "요청 상태의 환불만 실패 처리할 수 있습니다.");
        this.status = RefundStatus.FAILED;
        this.failReason = truncate(failReason);
    }

    public boolean isFullRefund() {
        return amount == payment.getAmount();
    }

    private void applyRequest(int amount, int proratedAmount, String reason, Long requestedByAdminId) {
        this.amount = amount;
        this.proratedAmount = proratedAmount;
        this.endsSubscription = RefundPolicy.endsSubscription(amount, proratedAmount);
        this.reason = reason;
        this.requestedByAdminId = requestedByAdminId;
    }

    private void validateRequest(Payment payment, int amount, String reason, Long requestedByAdminId) {
        Assert.notNull(payment, "결제는 필수입니다.");
        Assert.isTrue(amount > 0 && amount <= payment.getAmount(), "환불 금액은 1원 이상, 결제 금액 이하여야 합니다.");
        Assert.hasText(reason, "환불 사유는 필수입니다.");
        Assert.isTrue(reason.length() <= MAX_REASON_LENGTH, "환불 사유는 200자 이하여야 합니다.");
        Assert.notNull(requestedByAdminId, "처리 관리자는 필수입니다.");
    }

    private static String newIdempotencyKey() {
        return "refund-" + UUID.randomUUID().toString().replace("-", "");
    }

    private static @Nullable String truncate(@Nullable String value) {
        if (value == null || value.length() <= MAX_FAIL_REASON_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_FAIL_REASON_LENGTH);
    }
}
