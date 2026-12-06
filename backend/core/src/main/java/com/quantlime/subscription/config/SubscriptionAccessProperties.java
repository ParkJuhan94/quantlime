package com.quantlime.subscription.config;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@RequiredArgsConstructor
@ConfigurationProperties(prefix = "subscription.access")
public class SubscriptionAccessProperties {

    // 공개 체험 모드(2026-12-06). true면 구독·로그인 여부와 무관하게 스코어·랭킹·백테스트
    // 조회를 연다(SubscriptionService.hasPremiumAccess). 결제·구독 흐름과 구독자 대상 알림
    // 발송은 그대로 두므로, false로 돌리면 바로 원래 잠금으로 돌아간다. 미설정이면 false.
    private final boolean open;
}
