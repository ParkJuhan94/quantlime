package com.quantlime.subscription.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.quantlime.common.exception.NotFoundException;
import com.quantlime.common.exception.ValidationException;
import com.quantlime.notification.domain.NotificationType;
import com.quantlime.notification.service.FcmPushService;
import com.quantlime.outbox.implement.OutboxEventAppender;
import com.quantlime.subscription.SubscriptionFixture;
import com.quantlime.subscription.SubscriptionPlanFixture;
import com.quantlime.subscription.config.SubscriptionAccessProperties;
import com.quantlime.subscription.domain.Subscription;
import com.quantlime.subscription.domain.SubscriptionPlan;
import com.quantlime.subscription.domain.SubscriptionStatus;
import com.quantlime.subscription.implement.SubscriptionAppender;
import com.quantlime.subscription.implement.SubscriptionReader;
import com.quantlime.subscription.repository.SubscriptionRepository;
import com.quantlime.user.UserFixture;
import com.quantlime.user.domain.User;
import com.quantlime.user.service.UserService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private UserService userService;

    @Mock
    private FcmPushService fcmPushService;

    @Mock
    private OutboxEventAppender outboxEventAppender;

    private SubscriptionService subscriptionService;

    @BeforeEach
    void setUp() {
        subscriptionService = new SubscriptionService(
            new SubscriptionReader(subscriptionRepository), new SubscriptionAppender(subscriptionRepository),
            userService, fcmPushService, outboxEventAppender, Clock.systemDefaultZone(),
            new SubscriptionAccessProperties(false));
    }

    private final User user = UserFixture.createUser();
    private final SubscriptionPlan plan = SubscriptionPlanFixture.createPlan();

    @Test
    @DisplayName("[구독중인 사용자가 자동갱신을 해지하면 autoRenew가 꺼진다]")
    void cancelAutoRenew_active_turnsOffAutoRenew() {
        // given
        Long userId = 1L;
        Subscription subscription = SubscriptionFixture.createSubscription(user, plan);
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.of(subscription));

        // when
        subscriptionService.cancelAutoRenew(userId);

        // then
        assertThat(subscription.isAutoRenew()).isFalse();
        assertThat(subscription.getNextBillingAt()).isNull();
    }

    @Test
    @DisplayName("[구독이 없는 사용자가 해지를 요청하면 404를 던진다]")
    void cancelAutoRenew_notFound_throwsNotFoundException() {
        // given
        Long userId = 1L;
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> subscriptionService.cancelAutoRenew(userId))
            .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("[이미 PAST_DUE 상태인 구독을 해지하려 하면 400을 던진다]")
    void cancelAutoRenew_notActive_throwsValidationException() {
        // given
        Long userId = 1L;
        Subscription subscription = SubscriptionFixture.createSubscription(user, plan);
        subscription.recordRenewalFailure();
        subscription.recordRenewalFailure();
        subscription.recordRenewalFailure();
        subscription.markPastDue();
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.of(subscription));

        // when & then
        assertThatThrownBy(() -> subscriptionService.cancelAutoRenew(userId))
            .isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("[해지 후 기간이 끝난 구독을 만료 처리하고 재구독을 안내한다]")
    void expireLapsedSubscriptions_expiresEligibleSubscriptions() {
        // given
        Subscription subscription = SubscriptionFixture.createSubscription(user, plan);
        subscription.cancelAutoRenew();
        given(subscriptionRepository.findAllExpiredWithoutAutoRenew(
            SubscriptionStatus.ACTIVE, LocalDate.now())).willReturn(List.of(subscription));

        // when
        subscriptionService.expireLapsedSubscriptions();

        // then
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(subscription.isAutoRenew()).isFalse();
        verify(fcmPushService).sendToUser(eq(user.getId()), eq(NotificationType.SUBSCRIPTION_EXPIRED),
            anyString(), anyString(), eq("/subscribe"));
    }

    @Test
    @DisplayName("[구독 이력이 없는 사용자는 새로 구독을 시작한다]")
    void activateOrResubscribe_noExisting_createsNewSubscription() {
        // given
        Long userId = 1L;
        given(userService.getById(userId)).willReturn(user);
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.empty());
        given(subscriptionRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        // when
        Subscription result = subscriptionService.activateOrResubscribe(userId, plan, "bk-1", 0);

        // then
        assertThat(result.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(result.getBillingKey()).isEqualTo("bk-1");
        assertThat(result.getPlan()).isEqualTo(plan);
    }

    @Test
    @DisplayName("[만료된 구독이 있으면 같은 row를 재구독 상태로 되돌린다]")
    void activateOrResubscribe_existingExpired_resubscribesInPlace() {
        // given
        Long userId = 1L;
        Subscription existing = SubscriptionFixture.createSubscription(user, plan);
        existing.cancelAutoRenew();
        existing.expire();
        given(userService.getById(userId)).willReturn(user);
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.of(existing));

        SubscriptionPlan newPlan = SubscriptionPlanFixture.createPlan("PLAN_12M", "12개월 플랜", 12, 94800);

        // when
        Subscription result = subscriptionService.activateOrResubscribe(userId, newPlan, "bk-2", 6);

        // then
        assertThat(result).isSameAs(existing);
        assertThat(result.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(result.getPlan()).isEqualTo(newPlan);
        assertThat(result.getBillingKey()).isEqualTo("bk-2");
        assertThat(result.getInstallmentMonths()).isEqualTo(6);
        assertThat(result.isAutoRenew()).isTrue();
    }

    @Test
    @DisplayName("[비로그인(userId=null)은 프리미엄이 아니다]")
    void hasActivePremium_nullUserId_returnsFalse() {
        // when & then
        assertThat(subscriptionService.hasActivePremium(null)).isFalse();
    }

    @Test
    @DisplayName("[공개 체험 모드가 꺼져 있으면 비로그인은 프리미엄 기능을 볼 수 없다]")
    void hasPremiumAccess_closed_nullUserId_returnsFalse() {
        // when & then
        assertThat(subscriptionService.hasPremiumAccess(null)).isFalse();
    }

    @Test
    @DisplayName("[공개 체험 모드가 켜져 있으면 비로그인도 프리미엄 기능을 볼 수 있지만 구독 판정은 그대로다]")
    void hasPremiumAccess_open_nullUserId_returnsTrue() {
        // given
        SubscriptionService openService = new SubscriptionService(
            new SubscriptionReader(subscriptionRepository), new SubscriptionAppender(subscriptionRepository),
            userService, fcmPushService, outboxEventAppender, Clock.systemDefaultZone(),
            new SubscriptionAccessProperties(true));

        // when & then
        assertThat(openService.hasPremiumAccess(null)).isTrue();
        assertThat(openService.hasActivePremium(null)).isFalse();
    }

    @Test
    @DisplayName("[구독 이력이 없는 사용자는 프리미엄이 아니다]")
    void hasActivePremium_noSubscription_returnsFalse() {
        // given
        Long userId = 1L;
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.empty());

        // when & then
        assertThat(subscriptionService.hasActivePremium(userId)).isFalse();
    }

    @Test
    @DisplayName("[ACTIVE 상태인 구독자는 프리미엄이다]")
    void hasActivePremium_active_returnsTrue() {
        // given
        Long userId = 1L;
        Subscription subscription = SubscriptionFixture.createSubscription(user, plan);
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.of(subscription));

        // when & then
        assertThat(subscriptionService.hasActivePremium(userId)).isTrue();
    }

    @Test
    @DisplayName("[해지했지만 아직 현재 주기가 안 끝난 구독자는 여전히 프리미엄이다]")
    void hasActivePremium_cancelledWithinPeriod_returnsTrue() {
        // given
        Long userId = 1L;
        Subscription subscription = SubscriptionFixture.createSubscription(user, plan);
        subscription.cancelAutoRenew();
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.of(subscription));

        // when & then
        assertThat(subscriptionService.hasActivePremium(userId)).isTrue();
    }

    @Test
    @DisplayName("[PAST_DUE 상태인 구독자는 프리미엄이 아니다]")
    void hasActivePremium_pastDue_returnsFalse() {
        // given
        Long userId = 1L;
        Subscription subscription = SubscriptionFixture.createSubscription(user, plan);
        subscription.recordRenewalFailure();
        subscription.recordRenewalFailure();
        subscription.recordRenewalFailure();
        subscription.markPastDue();
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.of(subscription));

        // when & then
        assertThat(subscriptionService.hasActivePremium(userId)).isFalse();
    }

    @Test
    @DisplayName("[EXPIRED 상태인 구독자는 프리미엄이 아니다]")
    void hasActivePremium_expired_returnsFalse() {
        // given
        Long userId = 1L;
        Subscription subscription = SubscriptionFixture.createSubscription(user, plan);
        subscription.cancelAutoRenew();
        subscription.expire();
        given(subscriptionRepository.findByUser_Id(userId)).willReturn(Optional.of(subscription));

        // when & then
        assertThat(subscriptionService.hasActivePremium(userId)).isFalse();
    }
}
