package com.quantlime.payment.repository;

import com.quantlime.payment.domain.Payment;
import com.quantlime.payment.domain.PaymentStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    List<Payment> findAllByUser_IdOrderByCreatedAtDesc(Long userId);

    // 구독 갱신 멱등성 체크(2026-09-24, 카프카 다도메인 확장) - 결정론적
    // orderId(subscriptionId+과금주기)로 이미 성공 처리된 결제가 있으면
    // Toss를 다시 부르지 않는다. PaymentService.chargeRenewal 참고.
    boolean existsByOrderIdAndStatusIn(String orderId, Collection<PaymentStatus> statuses);

    // 관리자 환불 대상 판정 - 이 구독에서 실패를 뺀 가장 최근 결제가 "현재 주기 결제"다(RefundRecorder 참고)
    Optional<Payment> findFirstBySubscription_IdAndStatusNotOrderByIdDesc(Long subscriptionId, PaymentStatus status);
}
