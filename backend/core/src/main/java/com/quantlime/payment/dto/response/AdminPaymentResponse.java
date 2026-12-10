package com.quantlime.payment.dto.response;

import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

public record AdminPaymentResponse(
    Long paymentId,
    String orderId,
    int amount,
    String status,
    boolean renewal,
    @Nullable String failReason,
    @Nullable LocalDateTime approvedAt,
    LocalDateTime createdAt,
    @Nullable RefundDetailResponse refund
) {
}
