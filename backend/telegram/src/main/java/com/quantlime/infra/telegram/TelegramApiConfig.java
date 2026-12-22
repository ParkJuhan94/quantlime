package com.quantlime.infra.telegram;

import com.quantlime.common.config.HttpClientFactorySupport;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
@RequiredArgsConstructor
@EnableConfigurationProperties(TelegramApiProperties.class)
public class TelegramApiConfig {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(15);

    // 기사 페이지는 앞부분만 읽고, 한 번에 여러 건을 차례로 열어 하나가 느려도 수집 전체가 늘어지지 않게 짧게 둔다
    private static final Duration LINK_TITLE_READ_TIMEOUT = Duration.ofSeconds(5);

    private final TelegramApiProperties properties;

    @Bean
    public RestClient telegramRestClient() {
        return RestClient.builder()
            .baseUrl(properties.getBaseUrl())
            .defaultHeader("User-Agent", properties.getUserAgent())
            .defaultHeader("Accept-Language", "ko,en;q=0.8")
            .requestFactory(HttpClientFactorySupport.create(CONNECT_TIMEOUT, READ_TIMEOUT))
            .build();
    }

    @Bean
    public RestClient linkTitleRestClient() {
        return RestClient.builder()
            .defaultHeader("User-Agent", properties.getUserAgent())
            .defaultHeader("Accept-Language", "ko,en;q=0.8")
            .requestFactory(HttpClientFactorySupport.create(CONNECT_TIMEOUT, LINK_TITLE_READ_TIMEOUT))
            .build();
    }
}
