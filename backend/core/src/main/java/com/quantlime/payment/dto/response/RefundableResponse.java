package com.quantlime.payment.dto.response;

// 지금 환불할 수 있는 결제(이용 중인 구독의 현재 주기 결제)와 오늘 기준 일할액.
public record RefundableResponse(
    Long paymentId,
    int paidAmount,
    int proratedAmount
) {
}
