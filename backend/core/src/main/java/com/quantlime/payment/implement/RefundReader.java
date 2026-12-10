package com.quantlime.payment.implement;

import com.quantlime.payment.domain.Refund;
import com.quantlime.payment.repository.RefundRepository;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@link RefundRepository} 조회를 감싸는 구현 레이어. */
@Component
@RequiredArgsConstructor
public class RefundReader {

    private final RefundRepository refundRepository;

    public Optional<Refund> findByPaymentId(Long paymentId) {
        return refundRepository.findByPayment_Id(paymentId);
    }

    /** 결제 id → 환불. 결제당 환불은 하나라(uk_refund_payment) 키가 겹치지 않는다. */
    public Map<Long, Refund> findAllByPaymentIds(Collection<Long> paymentIds) {
        if (paymentIds.isEmpty()) {
            return Map.of();
        }
        return refundRepository.findAllByPayment_IdIn(paymentIds).stream()
            .collect(Collectors.toMap(refund -> refund.getPayment().getId(), Function.identity()));
    }
}
