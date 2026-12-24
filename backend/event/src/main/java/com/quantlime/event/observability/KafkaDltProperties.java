package com.quantlime.event.observability;

import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * DLT 관측 설정. {@code slack-suppressed-domains}에 든 도메인은 Slack 알림만 보내지 않는다 -
 * Prometheus 카운터({@code dlt.messages})는 그대로 증가해 Alertmanager 규칙/라우팅이 판단한다.
 *
 * <p>종목마다 한 건씩 쌓일 수 있는 가격 갱신처럼 건별 알림이 쏟아지는 도메인에 쓴다
 * ({@code application-prod.yml}). 기본값은 빈 집합이라 로컬/테스트는 모든 도메인을 그대로 알린다.
 */
@ConfigurationProperties(prefix = "kafka.dlt")
public record KafkaDltProperties(@DefaultValue Set<String> slackSuppressedDomains) {
}
