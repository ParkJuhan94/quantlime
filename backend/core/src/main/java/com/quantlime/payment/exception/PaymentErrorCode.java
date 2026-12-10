package com.quantlime.payment.exception;

import com.quantlime.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum PaymentErrorCode implements ErrorCode {

    BILLING_KEY_ISSUANCE_FAILED("빌링키 발급에 실패했습니다.", "PAY_000"),
    PAYMENT_CHARGE_FAILED("결제 승인에 실패했습니다.", "PAY_001"),
    NOT_FOUND_PAYMENT("결제 내역을 찾을 수 없습니다.", "PAY_002"),
    INVALID_WEBHOOK_SIGNATURE("웹훅 서명이 유효하지 않습니다.", "PAY_003"),
    REFUND_NOT_FOUND("환불 내역을 찾을 수 없습니다.", "PAY_004"),
    REFUND_NOT_ALLOWED("환불할 수 없는 결제입니다. 이용 중인 구독의 최근 결제만 환불할 수 있습니다.", "PAY_005"),
    ALREADY_REFUNDED("이미 환불된 결제입니다.", "PAY_006"),
    INVALID_REFUND_AMOUNT("환불 금액은 1원 이상, 결제 금액 이하여야 합니다.", "PAY_007"),
    REFUND_IN_PROGRESS("같은 결제의 환불이 처리 중입니다. 잠시 후 다시 시도해주세요.", "PAY_008"),
    REFUND_PENDING_MISMATCH("결과를 확인하지 못한 이전 환불 요청이 있습니다. 같은 금액·사유로 다시 시도해 결과를 확정해주세요.",
        "PAY_009"),
    REFUND_REJECTED("토스페이먼츠가 환불을 거절했습니다. 결제 내역의 실패 사유를 확인해주세요.", "PAY_010"),
    REFUND_RESULT_UNKNOWN("환불 결과를 확인하지 못했습니다. 같은 요청으로 다시 시도하면 결과가 확정됩니다(이중 환불되지 않음).",
        "PAY_011");

    private final String message;
    private final String code;
}
