package com.quantlime.payment.dto.response;

import com.quantlime.subscription.dto.response.SubscriptionResponse;
import java.util.List;
import org.jspecify.annotations.Nullable;

// 같은 이메일의 소셜 계정이 여럿일 수 있어 사용자 단위로 묶는다. refundable이 null이면 지금 환불할 결제가 없다.
public record AdminUserPaymentsResponse(
    Long userId,
    @Nullable String email,
    String nickname,
    String provider,
    @Nullable SubscriptionResponse subscription,
    List<AdminPaymentResponse> payments,
    @Nullable RefundableResponse refundable
) {
}
