package com.quantlime.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class RefundPolicyTest {

    // 2026-01-01 ~ 2026-04-01: 90일, 3개월 플랜 23,700원
    private static final LocalDate START = LocalDate.of(2026, 1, 1);
    private static final LocalDate END = LocalDate.of(2026, 4, 1);
    private static final int PAID = 23_700;

    @Test
    @DisplayName("[결제 당일 환불이면 그날을 쓴 날로 쳐 하루치가 빠진다 - 23,700 × 89/90 = 23,436.6 → 내림 23,436]")
    void proratedAmount_onStartDay_excludesToday() {
        assertThat(RefundPolicy.proratedAmount(PAID, START, END, START)).isEqualTo(23_436);
    }

    @Test
    @DisplayName("[중간에 환불하면 남은 일수(종료일 - 환불일 - 1) 비례로 원 단위 내림한다 - 30일 남음 → 23,700 × 29/90 = 7,636.6 → 7,636]")
    void proratedAmount_midPeriod_floorsToWon() {
        assertThat(RefundPolicy.proratedAmount(PAID, START, END, LocalDate.of(2026, 3, 2))).isEqualTo(7_636);
    }

    @Test
    @DisplayName("[기간 마지막 날이나 기간이 지난 뒤에는 일할액이 0이다]")
    void proratedAmount_lastDayOrAfter_isZero() {
        assertThat(RefundPolicy.proratedAmount(PAID, START, END, LocalDate.of(2026, 3, 31))).isZero();
        assertThat(RefundPolicy.proratedAmount(PAID, START, END, END.plusDays(3))).isZero();
    }

    @Test
    @DisplayName("[12개월 94,800원 플랜을 3개월 쓰고 환불하면 약 71,000원이다]")
    void proratedAmount_yearlyPlanAfterThreeMonths() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2027, 1, 1); // 365일

        int prorated = RefundPolicy.proratedAmount(94_800, start, end, LocalDate.of(2026, 4, 1)); // 275일 남음, 환불일 빼고 274일

        assertThat(prorated).isEqualTo(71_164);
    }

    @Test
    @DisplayName("[환불액이 일할액 이상이면 구독을 끝내고, 미만(보상성 일부 환불)이면 유지한다]")
    void endsSubscription_comparesWithProratedAmount() {
        assertThat(RefundPolicy.endsSubscription(7_636, 7_636)).isTrue();
        assertThat(RefundPolicy.endsSubscription(23_700, 7_636)).isTrue();
        assertThat(RefundPolicy.endsSubscription(3_000, 7_636)).isFalse();
    }
}
