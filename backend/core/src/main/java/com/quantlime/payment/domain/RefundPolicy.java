package com.quantlime.payment.domain;

import static lombok.AccessLevel.PRIVATE;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import lombok.NoArgsConstructor;
import org.springframework.util.Assert;

/**
 * 관리자 환불의 일할 계산 규칙(2026-12-10 결정). 플랜이 3·6·12개월 선불이라 남은 기간만큼 돌려준다.
 *
 * <ul>
 *   <li>일할액 = 결제액 × (기간 종료일 - 환불일 - 1) / 기간 총일수, 원 단위 내림. 환불일은 이미 쓴 날로 친다</li>
 *   <li>환불액이 일할액 이상이면 남은 기간을 전부 돌려준 것이라 구독을 바로 끝낸다. 미만이면(장애 보상 같은 일부
 *       환불) 구독을 유지한다 - "돈을 돌려준 기간은 쓸 수 없다"</li>
 * </ul>
 */
@NoArgsConstructor(access = PRIVATE)
public final class RefundPolicy {

    public static int proratedAmount(int paidAmount, LocalDate periodStart, LocalDate periodEnd, LocalDate today) {
        Assert.isTrue(paidAmount > 0, "결제 금액은 0보다 커야 합니다.");
        Assert.isTrue(periodStart.isBefore(periodEnd), "구독 기간 시작일은 종료일보다 앞이어야 합니다.");
        long totalDays = ChronoUnit.DAYS.between(periodStart, periodEnd);
        long remainingDays = Math.max(0, ChronoUnit.DAYS.between(today, periodEnd) - 1);
        long cappedRemaining = Math.min(remainingDays, totalDays);
        return (int) (paidAmount * cappedRemaining / totalDays);
    }

    public static boolean endsSubscription(int refundAmount, int proratedAmount) {
        return refundAmount >= proratedAmount;
    }
}
