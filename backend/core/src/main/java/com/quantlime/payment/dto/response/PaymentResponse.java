package com.quantlime.payment.dto.response;

import java.time.LocalDateTime;

public record PaymentResponse(
    String orderId,
    int amount,
    int installmentMonths,
    String status,
    boolean renewal,
    // 완료된 환불액(없으면 0). 부분 환불은 status가 "결제 완료"로 남으므로 이 값으로 보여준다(2026-12-10)
    int refundedAmount,
    LocalDateTime approvedAt,
    LocalDateTime createdAt
) {
}
