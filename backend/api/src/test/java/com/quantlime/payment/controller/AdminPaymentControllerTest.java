package com.quantlime.payment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.auth.jwt.JwtTokenProvider;
import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.infra.tosspayments.dto.TossPaymentCancelResponse;
import com.quantlime.infra.tosspayments.exception.TossPaymentsErrorCode;
import com.quantlime.notification.domain.NotificationType;
import com.quantlime.notification.repository.NotificationRepository;
import com.quantlime.payment.domain.Payment;
import com.quantlime.payment.domain.PaymentStatus;
import com.quantlime.payment.domain.Refund;
import com.quantlime.payment.domain.RefundPolicy;
import com.quantlime.payment.domain.RefundStatus;
import com.quantlime.payment.repository.PaymentRepository;
import com.quantlime.payment.repository.RefundRepository;
import com.quantlime.subscription.SubscriptionPlanFixture;
import com.quantlime.subscription.domain.Subscription;
import com.quantlime.subscription.domain.SubscriptionPlan;
import com.quantlime.subscription.domain.SubscriptionStatus;
import com.quantlime.subscription.repository.SubscriptionPlanRepository;
import com.quantlime.subscription.repository.SubscriptionRepository;
import com.quantlime.support.MockedServicesApiTestSupport;
import com.quantlime.user.domain.OAuthProvider;
import com.quantlime.user.domain.User;
import com.quantlime.user.domain.UserRole;
import com.quantlime.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * 관리자 환불 통합 테스트(2026-12-10). 토스 클라이언트만 목이고 DB·Redis 락·트랜잭션 경계는 실제다.
 */
@Tag("integration")
class AdminPaymentControllerTest extends MockedServicesApiTestSupport {

    private static final int PAID = 23_700;
    private static final String PAYMENT_KEY = "pk-current";

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private RefundRepository refundRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private Clock clock;

    private String adminToken;
    private User admin;
    private User customer;
    private Subscription subscription;
    private Payment payment;

    @BeforeEach
    void setUp() {
        admin = userRepository.save(User.of("admin@quantlime.test", "관리자", null, OAuthProvider.GOOGLE, "admin"));
        adminToken = jwtTokenProvider.createAccessToken(admin.getId(), UserRole.ADMIN);
        customer = userRepository.save(User.of("buyer@quantlime.test", "구독자", null, OAuthProvider.KAKAO, "buyer"));
        SubscriptionPlan plan = subscriptionPlanRepository.save(SubscriptionPlanFixture.createPlan());
        // 오늘이 기간 가운데쯤 오도록 30일 전에 시작한 3개월 구독
        subscription = subscriptionRepository.save(
            Subscription.activate(customer, plan, "billing-key", 0, today().minusDays(30)));
        payment = paymentRepository.save(
            Payment.success(customer, subscription, "SUB-1", PAID, 0, PAYMENT_KEY, false));
    }

    @Test
    @DisplayName("[이메일로 조회하면 구독·결제와 지금 환불할 결제의 오늘 기준 일할액이 나온다]")
    void findUserPayments_returnsRefundableWithProratedAmount() throws Exception {
        mockMvc.perform(get("/api/admin/payments/users").param("email", " buyer@quantlime.test ")
                .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].userId").value(customer.getId()))
            .andExpect(jsonPath("$[0].subscription.status").value("구독중"))
            .andExpect(jsonPath("$[0].payments[0].paymentId").value(payment.getId()))
            .andExpect(jsonPath("$[0].payments[0].refund").doesNotExist())
            .andExpect(jsonPath("$[0].refundable.paymentId").value(payment.getId()))
            .andExpect(jsonPath("$[0].refundable.proratedAmount").value(prorated()));
    }

    @Test
    @DisplayName("[일할액만큼 환불하면 부분취소로 토스에 보내고, 결제는 '결제 완료' 그대로·구독은 즉시 만료·환불 알림이 저장된다]")
    void refund_proratedAmount_endsSubscriptionAndKeepsPaymentDone() throws Exception {
        // given
        int prorated = prorated();
        givenTossCancelSucceeds(prorated);

        // when
        refund(payment.getId(), prorated, "고객 요청")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.amount").value(prorated))
            .andExpect(jsonPath("$.fullRefund").value(false))
            .andExpect(jsonPath("$.subscriptionEnded").value(true));

        // then
        Refund refund = refundRepository.findByPayment_Id(payment.getId()).orElseThrow();
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.DONE);
        assertThat(refund.getRequestedByAdminId()).isEqualTo(admin.getId());
        assertThat(refund.getTossTransactionKey()).isEqualTo("tx-1");
        verify(tossPaymentsApiClient).cancelPayment(PAYMENT_KEY, "고객 요청", prorated, refund.getIdempotencyKey());
        assertThat(paymentRepository.findById(payment.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.DONE);
        Subscription after = subscriptionRepository.findById(subscription.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(after.isAutoRenew()).isFalse();
        assertThat(notificationRepository.findAll()).singleElement()
            .satisfies(n -> assertThat(n.getType()).isEqualTo(NotificationType.PAYMENT_REFUNDED));
    }

    @Test
    @DisplayName("[결제 금액 전체를 환불하면 결제가 '결제 취소'가 되고 사용자 결제 내역에 환불액이 나온다]")
    void refund_fullAmount_cancelsPaymentAndShowsInUserHistory() throws Exception {
        givenTossCancelSucceeds(PAID);

        refund(payment.getId(), PAID, "중복 결제")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fullRefund").value(true))
            .andExpect(jsonPath("$.subscriptionEnded").value(true));

        assertThat(paymentRepository.findById(payment.getId()).orElseThrow().getStatus())
            .isEqualTo(PaymentStatus.CANCELED);
        String customerToken = jwtTokenProvider.createAccessToken(customer.getId(), customer.getRole());
        mockMvc.perform(get("/api/subscription/payments").header(HttpHeaders.AUTHORIZATION, bearer(customerToken)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].status").value("결제 취소"))
            .andExpect(jsonPath("$[0].refundedAmount").value(PAID));
    }

    @Test
    @DisplayName("[일할액보다 적게(보상성) 환불하면 구독이 유지된다]")
    void refund_lessThanProrated_keepsSubscriptionActive() throws Exception {
        givenTossCancelSucceeds(1_000);

        refund(payment.getId(), 1_000, "장애 보상")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subscriptionEnded").value(false));

        assertThat(subscriptionRepository.findById(subscription.getId()).orElseThrow().getStatus())
            .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    @DisplayName("[환불은 결제당 한 번이라 두 번째 요청은 PAY_006이고 토스를 다시 부르지 않는다]")
    void refund_twice_rejectsSecond() throws Exception {
        givenTossCancelSucceeds(1_000);
        refund(payment.getId(), 1_000, "장애 보상").andExpect(status().isOk());

        refund(payment.getId(), 1_000, "장애 보상")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PAY_006"));

        verify(tossPaymentsApiClient, times(1)).cancelPayment(anyString(), anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("[토스가 4xx로 거절하면 PAY_010·FAILED로 남고, 다시 요청하면 새 멱등키로 보내 성공한다]")
    void refund_rejectedByToss_recordsFailureAndRetriesWithNewKey() throws Exception {
        // given
        given(tossPaymentsApiClient.cancelPayment(anyString(), anyString(), anyInt(), anyString()))
            .willThrow(new ExternalApiException(TossPaymentsErrorCode.PAYMENT_CANCEL_FAILED,
                HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", HttpHeaders.EMPTY,
                    "{\"code\":\"NOT_CANCELABLE_PAYMENT\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8)));

        // when
        refund(payment.getId(), 1_000, "장애 보상")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PAY_010"));

        // then
        Refund failed = refundRepository.findByPayment_Id(payment.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(RefundStatus.FAILED);
        assertThat(failed.getFailReason()).contains("NOT_CANCELABLE_PAYMENT");
        String firstKey = failed.getIdempotencyKey();

        givenTossCancelSucceeds(1_000);
        refund(payment.getId(), 1_000, "장애 보상").andExpect(status().isOk());
        Refund done = refundRepository.findByPayment_Id(payment.getId()).orElseThrow();
        assertThat(done.getStatus()).isEqualTo(RefundStatus.DONE);
        assertThat(done.getIdempotencyKey()).isNotEqualTo(firstKey);
    }

    @Test
    @DisplayName("[토스 응답을 못 받으면 503(PAY_011)·REQUESTED로 남고, 같은 요청을 다시 보내면 같은 멱등키로 확정된다]")
    void refund_unknownResult_retriesWithSameKey() throws Exception {
        // given - 첫 호출은 타임아웃
        given(tossPaymentsApiClient.cancelPayment(anyString(), anyString(), anyInt(), anyString()))
            .willThrow(new ExternalApiException(TossPaymentsErrorCode.PAYMENT_CANCEL_FAILED,
                new ResourceAccessException("Read timed out")));
        refund(payment.getId(), 1_000, "장애 보상")
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("PAY_011"));
        Refund pending = refundRepository.findByPayment_Id(payment.getId()).orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(RefundStatus.REQUESTED);

        // 금액이 다르면 다른 요청이라 같은 키로 보낼 수 없다
        refund(payment.getId(), 2_000, "장애 보상")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PAY_009"));

        // when - 같은 금액·사유로 재시도
        givenTossCancelSucceeds(1_000);
        refund(payment.getId(), 1_000, "장애 보상").andExpect(status().isOk());

        // then
        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(tossPaymentsApiClient, times(2)).cancelPayment(eq(PAYMENT_KEY), eq("장애 보상"), eq(1_000), keys.capture());
        assertThat(keys.getAllValues()).containsOnly(pending.getIdempotencyKey());
        assertThat(refundRepository.findByPayment_Id(payment.getId()).orElseThrow().getStatus())
            .isEqualTo(RefundStatus.DONE);
    }

    @Test
    @DisplayName("[지난 주기 결제는 환불할 수 없다(PAY_005)]")
    void refund_previousPeriodPayment_isNotAllowed() throws Exception {
        Payment latest = paymentRepository.save(
            Payment.success(customer, subscription, "SUB-RENEWAL-1", PAID, 0, "pk-renewal", true));

        refund(payment.getId(), 1_000, "장애 보상")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PAY_005"));

        assertThat(latest.getId()).isGreaterThan(payment.getId());
        verify(tossPaymentsApiClient, never()).cancelPayment(anyString(), anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("[결제 금액을 넘는 환불은 PAY_007, 사유가 없으면 400]")
    void refund_invalidRequest_isRejected() throws Exception {
        refund(payment.getId(), PAID + 1, "장애 보상")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PAY_007"));
        refund(payment.getId(), 1_000, " ")
            .andExpect(status().isBadRequest());

        verify(tossPaymentsApiClient, never()).cancelPayment(anyString(), anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("[일반 사용자 토큰이면 403이고 토스를 부르지 않는다]")
    void refund_asNormalUser_isForbidden() throws Exception {
        String userToken = jwtTokenProvider.createAccessToken(customer.getId(), customer.getRole());

        mockMvc.perform(post("/api/admin/payments/{paymentId}/refund", payment.getId())
                .header(HttpHeaders.AUTHORIZATION, bearer(userToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(1_000, "장애 보상")))
            .andExpect(status().isForbidden());

        verify(tossPaymentsApiClient, never()).cancelPayment(anyString(), anyString(), anyInt(), anyString());
    }

    // willThrow로 스텁한 뒤 다시 스텁하므로 given(mock.call())이 아니라 willReturn().given(mock) 형태로 쓴다
    // (given(mock.call()) 안의 호출이 앞서 건 willThrow를 실행해 버린다)
    private void givenTossCancelSucceeds(int amount) {
        willReturn(new TossPaymentCancelResponse(PAYMENT_KEY, "SUB-1", "PARTIAL_CANCELED", PAID, PAID - amount,
            List.of(new TossPaymentCancelResponse.Cancel("tx-1", amount, "사유", "2026-12-10T10:00:00+09:00"))))
            .given(tossPaymentsApiClient).cancelPayment(anyString(), anyString(), anyInt(), anyString());
    }

    private ResultActions refund(Long paymentId, int amount, String reason) throws Exception {
        return mockMvc.perform(post("/api/admin/payments/{paymentId}/refund", paymentId)
            .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body(amount, reason)));
    }

    private int prorated() {
        return RefundPolicy.proratedAmount(PAID, subscription.getCurrentPeriodStart(),
            subscription.getCurrentPeriodEnd(), today());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static String body(int amount, String reason) {
        return "{\"amount\":" + amount + ",\"reason\":\"" + reason + "\"}";
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
