package com.quantlime.payment.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// amount 기본값은 조회 응답의 refundable.proratedAmount(일할액). 결제 금액 이하로 바꿀 수 있고, 일할액 미만이면 구독이 유지된다.
public record RefundPaymentRequest(
    @Schema(description = "환불 금액(원). 일할액 이상이면 구독이 즉시 종료된다", example = "17000")
    @NotNull(message = "환불 금액은 필수입니다.") @Min(value = 1, message = "환불 금액은 1원 이상이어야 합니다.")
    Integer amount,
    @Schema(description = "환불 사유(토스 cancelReason으로도 전달, 200자 이하)", example = "고객 요청 - 서비스 불만족")
    @NotBlank(message = "환불 사유는 필수입니다.") @Size(max = 200, message = "환불 사유는 200자 이하여야 합니다.")
    String reason
) {
}
