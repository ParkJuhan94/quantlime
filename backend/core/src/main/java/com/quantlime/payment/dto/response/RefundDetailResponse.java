package com.quantlime.payment.dto.response;

import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

// status가 "환불 요청"이면 지난 호출이 결과를 못 받은 것 - 같은 금액·사유로 다시 요청하면 결과가 확정된다.
public record RefundDetailResponse(
    Long refundId,
    int amount,
    int proratedAmount,
    String status,
    String reason,
    boolean endsSubscription,
    Long requestedByAdminId,
    @Nullable String failReason,
    @Nullable LocalDateTime refundedAt,
    LocalDateTime requestedAt
) {
}
