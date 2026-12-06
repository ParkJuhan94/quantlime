package com.quantlime.subscription.service;

import com.quantlime.common.exception.NotFoundException;
import com.quantlime.common.exception.ValidationException;
import com.quantlime.notification.domain.NotificationType;
import com.quantlime.notification.service.FcmPushService;
import com.quantlime.outbox.domain.OutboxEventType;
import com.quantlime.outbox.implement.OutboxEventAppender;
import com.quantlime.subscription.config.SubscriptionAccessProperties;
import com.quantlime.subscription.domain.Subscription;
import com.quantlime.subscription.domain.SubscriptionPlan;
import com.quantlime.subscription.domain.SubscriptionStatus;
import com.quantlime.subscription.event.SubscriptionRenewalDueEvent;
import com.quantlime.subscription.exception.SubscriptionErrorCode;
import com.quantlime.subscription.implement.SubscriptionAppender;
import com.quantlime.subscription.implement.SubscriptionReader;
import com.quantlime.user.domain.User;
import com.quantlime.user.service.UserService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private final SubscriptionReader subscriptionReader;
    private final SubscriptionAppender subscriptionAppender;
    private final UserService userService;
    private final FcmPushService fcmPushService;
    private final OutboxEventAppender outboxEventAppender;
    private final Clock clock;
    private final SubscriptionAccessProperties accessProperties;

    @Transactional(readOnly = true)
    public Optional<Subscription> findByUserId(Long userId) {
        return subscriptionReader.findByUserId(userId);
    }

    // 스코어/백테스트 등 프리미엄 기능 게이팅에 쓰는 엔타이틀먼트 판정.
    // cancelAutoRenew()는 해지해도 현재 결제 주기가 끝날 때까지 status를
    // ACTIVE로 유지하므로(자동갱신만 끔) 이 기준을 그대로 써도 맞다 -
    // PAST_DUE(재시도 소진)·EXPIRED만 비구독으로 취급한다.
    @Transactional(readOnly = true)
    public boolean hasActivePremium(Long userId) {
        if (userId == null) {
            return false;
        }
        return subscriptionReader.findByUserId(userId)
            .map(subscription -> subscription.getStatus() == SubscriptionStatus.ACTIVE)
            .orElse(false);
    }

    // 스코어·랭킹·백테스트 "조회" 게이팅. 공개 체험 모드(subscription.access.open)면 비로그인까지
    // 열고, 아니면 hasActivePremium과 같다. 구독자 대상 알림처럼 실제 구독이 있어야 의미가 있는
    // 곳(발송 대상이 ACTIVE 구독자로 걸러짐)은 이 메서드가 아니라 hasActivePremium을 쓴다.
    @Transactional(readOnly = true)
    public boolean hasPremiumAccess(Long userId) {
        return accessProperties.isOpen() || hasActivePremium(userId);
    }

    @Transactional
    public void cancelAutoRenew(Long userId) {
        Subscription subscription = subscriptionReader.findByUserId(userId)
            .orElseThrow(() -> new NotFoundException(SubscriptionErrorCode.NOT_FOUND_SUBSCRIPTION));
        if (subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            throw new ValidationException(SubscriptionErrorCode.INVALID_SUBSCRIPTION_STATUS);
        }
        subscription.cancelAutoRenew();
        log.info("구독 자동갱신 해지: userId={}, subscriptionId={}", userId, subscription.getId());
    }

    // 카드 등록+첫 결제가 성공한 뒤 PaymentService가 호출한다. 결제
    // 승인은 트랜잭션 밖(외부 API 호출)에서 이미 끝난 상태이므로 여기선
    // 그 결과를 로컬 DB에 반영하는 것만 책임진다 - PaymentService 안에서
    // 이 메서드를 직접 만들지 않고 별도 빈으로 분리한 이유는 self-invocation
    // 시 @Transactional이 Spring AOP 프록시를 안 거쳐 무시되기 때문
    // (ScoreAppender를 별도 클래스로 분리했던 것과 동일한 이유,
    // CLAUDE.md Phase 3 작업기록 참고).
    @Transactional
    public Subscription activateOrResubscribe(
        Long userId, SubscriptionPlan plan, String billingKey, int installmentMonths) {
        User user = userService.getById(userId);
        return subscriptionReader.findByUserId(userId)
            .map(existing -> {
                existing.resubscribe(plan, billingKey, installmentMonths, LocalDate.now(clock));
                return existing;
            })
            .orElseGet(() -> subscriptionAppender.save(
                Subscription.activate(user, plan, billingKey, installmentMonths, LocalDate.now(clock))));
    }

    // 자동 갱신 스케줄러가 오늘 청구해야 할 구독의 id만 뽑아온다(엔티티를
    // 그대로 넘기면 이 읽기 전용 트랜잭션이 끝난 뒤 지연 로딩 접근 시
    // LazyInitializationException이 날 수 있어 id만 넘기고, 실제 청구는
    // PaymentService가 건별로 새 트랜잭션에서 다시 조회해 처리한다).
    @Transactional(readOnly = true)
    public List<Long> findSubscriptionIdsDueForRenewal() {
        return subscriptionReader
            .findAllByNextBillingAtAndAutoRenewTrueAndStatus(LocalDate.now(clock), SubscriptionStatus.ACTIVE)
            .stream()
            .map(Subscription::getId)
            .toList();
    }

    /**
     * 구독 한 건의 갱신 결제 요청을 아웃박스에 적재한다(2026-10-31). 커밋 직후 릴레이가 바로 발행하고, 브로커가
     * 멈춰 있으면 행이 남아 복구 뒤 폴링이 보낸다. 중복 방지 키가 "구독 + 결제 예정일"이라 스케줄러가 같은 날 다시
     * 돌아도 한 번만 적재된다.
     */
    @Transactional
    public void requestRenewal(Long subscriptionId) {
        Subscription subscription = subscriptionReader.getById(subscriptionId);
        LocalDate billingDate = Objects.requireNonNull(subscription.getNextBillingAt(),
            "갱신 대상 구독은 결제 예정일이 있어야 합니다");
        outboxEventAppender.append(OutboxEventType.SUBSCRIPTION_RENEWAL_DUE, String.valueOf(subscriptionId),
            OutboxEventType.SUBSCRIPTION_RENEWAL_DUE.name() + ":" + subscriptionId + ":" + billingDate,
            new SubscriptionRenewalDueEvent(subscriptionId, billingDate));
    }

    // 해지(autoRenew=false)했지만 아직 기간이 안 끝나 ACTIVE로 남아있던
    // 구독 중, 오늘 기준으로 기간이 끝난 것들을 EXPIRED로 정리한다.
    @Transactional
    public void expireLapsedSubscriptions() {
        List<Subscription> lapsed = subscriptionReader
            .findAllExpiredWithoutAutoRenew(SubscriptionStatus.ACTIVE, LocalDate.now(clock));
        lapsed.forEach(Subscription::expire);
        if (!lapsed.isEmpty()) {
            log.info("자동갱신 해지 후 기간 만료 처리: count={}", lapsed.size());
            lapsed.forEach(subscription -> fcmPushService.sendToUser(
                subscription.getUser().getId(), NotificationType.SUBSCRIPTION_EXPIRED,
                "구독이 만료됐어요", "구독 기간이 끝나 프리미엄 기능 이용이 제한돼요. 다시 구독하고 계속 이용해보세요.",
                "/subscribe"));
        }
    }
}
