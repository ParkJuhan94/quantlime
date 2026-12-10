package com.quantlime.infra.tosspayments;

import com.quantlime.common.util.ExternalApiInvoker;
import com.quantlime.infra.tosspayments.dto.TossBillingKeyResponse;
import com.quantlime.infra.tosspayments.dto.TossPaymentApprovalResponse;
import com.quantlime.infra.tosspayments.dto.TossPaymentCancelResponse;
import com.quantlime.infra.tosspayments.exception.TossPaymentsErrorCode;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Component
@RequiredArgsConstructor
public class TossPaymentsApiClient {

    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final RestClient tossPaymentsRestClient;

    public TossBillingKeyResponse issueBillingKey(String customerKey, String authKey) {
        return ExternalApiInvoker.call(
            TossPaymentsErrorCode.BILLING_KEY_ISSUANCE_FAILED,
            () -> tossPaymentsRestClient.post()
                .uri("/v1/billing/authorizations/issue")
                .body(Map.of("customerKey", customerKey, "authKey", authKey))
                .retrieve()
                .body(TossBillingKeyResponse.class),
            HttpClientErrorException.TooManyRequests.class,
            TossPaymentsErrorCode.RATE_LIMIT_EXCEEDED);
    }

    // installmentMonths: 0=일시불, 2~12=할부개월. 최초 가입 결제와 매 갱신
    // 결제가 모두 이 메서드 하나를 공유한다(호출부에서 renewal 여부만 다름).
    public TossPaymentApprovalResponse chargeWithBillingKey(
        String billingKey, String customerKey, String orderId, String orderName,
        int amount, int installmentMonths) {
        Map<String, Object> body = new HashMap<>();
        body.put("customerKey", customerKey);
        body.put("orderId", orderId);
        body.put("orderName", orderName);
        body.put("amount", amount);
        if (installmentMonths > 0) {
            body.put("cardInstallmentPlan", installmentMonths);
        }
        return ExternalApiInvoker.call(
            TossPaymentsErrorCode.PAYMENT_CHARGE_FAILED,
            () -> tossPaymentsRestClient.post()
                .uri("/v1/billing/{billingKey}", billingKey)
                .body(body)
                .retrieve()
                .body(TossPaymentApprovalResponse.class),
            HttpClientErrorException.TooManyRequests.class,
            TossPaymentsErrorCode.RATE_LIMIT_EXCEEDED);
    }

    /**
     * 결제를 {@code cancelAmount}만큼 취소한다(결제액과 같으면 전액, 작으면 부분취소). {@code idempotencyKey}는 토스
     * {@code Idempotency-Key} 헤더로 보낸다 - 타임아웃으로 결과를 모른 채 같은 키로 다시 부르면 토스가 처음 처리
     * 결과를 그대로 돌려줘 이중 환불이 나지 않는다. 결제 POST라 {@code @Retry}는 걸지 않는다(재시도는 호출부가 같은
     * 키로 명시적으로 한다).
     */
    public TossPaymentCancelResponse cancelPayment(
        String paymentKey, String cancelReason, int cancelAmount, String idempotencyKey) {
        return ExternalApiInvoker.call(
            TossPaymentsErrorCode.PAYMENT_CANCEL_FAILED,
            () -> tossPaymentsRestClient.post()
                .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                .header(IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                .body(Map.of("cancelReason", cancelReason, "cancelAmount", cancelAmount))
                .retrieve()
                .body(TossPaymentCancelResponse.class),
            HttpClientErrorException.TooManyRequests.class,
            TossPaymentsErrorCode.RATE_LIMIT_EXCEEDED);
    }
}
