package com.quantlime.infra.tosspayments.dto;

import java.util.List;

/**
 * 결제 취소 API 응답(토스 Payment 객체 중 환불 처리에 쓰는 필드만). {@code cancels}는 이 결제의 취소 이력 전체라
 * 이번 요청의 결과는 마지막 원소다. {@code balanceAmount}는 취소하고 남은 금액.
 */
public record TossPaymentCancelResponse(
    String paymentKey,
    String orderId,
    String status,
    int totalAmount,
    int balanceAmount,
    List<Cancel> cancels
) {

    public record Cancel(
        String transactionKey,
        int cancelAmount,
        String cancelReason,
        String canceledAt
    ) {
    }
}
