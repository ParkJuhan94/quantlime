package com.quantlime.payment.domain;

import com.quantlime.common.exception.ValidationException;
import com.quantlime.payment.exception.PaymentErrorCode;
import java.util.Arrays;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 환불 진행 상태. REQUESTED는 "토스를 부르기 직전에 남긴 기록"이라, 토스 응답을 못 받은 채(타임아웃·5xx) 남아 있으면
 * 실제로 취소됐는지 모르는 상태다 - 같은 멱등키로 다시 부르면 결과가 확정된다.
 */
@Getter
@RequiredArgsConstructor
public enum RefundStatus {

    REQUESTED("환불 요청"),
    DONE("환불 완료"),
    FAILED("환불 실패");

    private final String label;

    public static RefundStatus of(String label) {
        return Arrays.stream(values())
            .filter(status -> status.label.equals(label))
            .findFirst()
            .orElseThrow(() -> new ValidationException(PaymentErrorCode.REFUND_NOT_FOUND));
    }
}
