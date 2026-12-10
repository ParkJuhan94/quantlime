package com.quantlime.payment.repository;

import com.quantlime.payment.domain.Refund;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    Optional<Refund> findByPayment_Id(Long paymentId);

    List<Refund> findAllByPayment_IdIn(Collection<Long> paymentIds);
}
