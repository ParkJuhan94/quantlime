package com.quantlime.payment.dto.response;

public record RefundResponse(
    Long refundId,
    Long paymentId,
    int amount,
    int proratedAmount,
    boolean fullRefund,
    boolean subscriptionEnded
) {
}
