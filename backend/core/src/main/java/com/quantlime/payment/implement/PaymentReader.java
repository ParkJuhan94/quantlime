package com.quantlime.payment.implement;

import com.quantlime.common.exception.NotFoundException;
import com.quantlime.payment.domain.Payment;
import com.quantlime.payment.domain.PaymentStatus;
import com.quantlime.payment.exception.PaymentErrorCode;
import com.quantlime.payment.repository.PaymentRepository;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * {@link PaymentRepository} 조회를 감싸는 구현 레이어(Implementation) -
 * {@code PaymentService}가 Data Access(Repository)를 직접 건드리지 않고
 * 이 컴포넌트를 통해서만 결제 이력을 읽게 한다.
 */
@Component
@RequiredArgsConstructor
public class PaymentReader {

    private final PaymentRepository paymentRepository;

    /**
     * 같은 과금주기의 갱신 결제가 이미 성공 처리됐는지 확인한다 -
     * {@code PaymentService.chargeRenewal}의 멱등 체크가 이 값으로 분기한다.
     */
    // 환불로 CANCELED가 된 결제도 "처리된" 결제다(2026-12-10, 관리자 환불) - DONE만 보면 전액 환불된 갱신 결제의
    // orderId를 미처리로 보고 같은 주기를 다시 결제할 수 있다. 전액 환불은 구독을 EXPIRED로 만들어
    // Subscription.isRenewalDue가 먼저 거르지만, 멱등 체크 자체도 그 전제에 기대지 않게 한다.
    public boolean isAlreadyProcessed(String orderId) {
        return paymentRepository.existsByOrderIdAndStatusIn(
            orderId, List.of(PaymentStatus.DONE, PaymentStatus.CANCELED));
    }

    public Payment getById(Long paymentId) {
        return paymentRepository.findById(paymentId)
            .orElseThrow(() -> new NotFoundException(PaymentErrorCode.NOT_FOUND_PAYMENT));
    }

    /** 이 구독에서 실패를 뺀 가장 최근 결제(= 현재 주기를 산 결제). */
    public Optional<Payment> findLatestSettled(Long subscriptionId) {
        return paymentRepository.findFirstBySubscription_IdAndStatusNotOrderByIdDesc(
            subscriptionId, PaymentStatus.FAILED);
    }

    public List<Payment> getHistory(Long userId) {
        return paymentRepository.findAllByUser_IdOrderByCreatedAtDesc(userId);
    }
}
