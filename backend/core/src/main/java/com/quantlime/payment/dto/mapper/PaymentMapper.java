package com.quantlime.payment.dto.mapper;

import static lombok.AccessLevel.PRIVATE;

import com.quantlime.payment.domain.Payment;
import com.quantlime.payment.domain.Refund;
import com.quantlime.payment.domain.RefundStatus;
import com.quantlime.payment.dto.response.AdminPaymentResponse;
import com.quantlime.payment.dto.response.PaymentResponse;
import com.quantlime.payment.dto.response.RefundDetailResponse;
import com.quantlime.payment.dto.response.RefundResponse;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

@NoArgsConstructor(access = PRIVATE)
public final class PaymentMapper {

    public static PaymentResponse toPaymentResponse(Payment payment, @Nullable Refund refund) {
        return new PaymentResponse(
            payment.getOrderId(),
            payment.getAmount(),
            payment.getInstallmentMonths(),
            payment.getStatus().getLabel(),
            payment.isRenewal(),
            refund != null && refund.getStatus() == RefundStatus.DONE ? refund.getAmount() : 0,
            payment.getApprovedAt(),
            payment.getCreatedAt()
        );
    }

    public static AdminPaymentResponse toAdminPaymentResponse(Payment payment, @Nullable Refund refund) {
        return new AdminPaymentResponse(
            payment.getId(),
            payment.getOrderId(),
            payment.getAmount(),
            payment.getStatus().getLabel(),
            payment.isRenewal(),
            payment.getFailReason(),
            payment.getApprovedAt(),
            payment.getCreatedAt(),
            refund == null ? null : toRefundDetailResponse(refund)
        );
    }

    public static RefundDetailResponse toRefundDetailResponse(Refund refund) {
        return new RefundDetailResponse(
            refund.getId(),
            refund.getAmount(),
            refund.getProratedAmount(),
            refund.getStatus().getLabel(),
            refund.getReason(),
            refund.isEndsSubscription(),
            refund.getRequestedByAdminId(),
            refund.getFailReason(),
            refund.getRefundedAt(),
            refund.getCreatedAt()
        );
    }

    public static RefundResponse toRefundResponse(Long refundId, Long paymentId, int amount, int proratedAmount,
                                                  boolean fullRefund, boolean subscriptionEnded) {
        return new RefundResponse(refundId, paymentId, amount, proratedAmount, fullRefund, subscriptionEnded);
    }
}
