package com.quantlime.infra.s3;

import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** 자격 증명은 EC2 인스턴스 역할에서 받는다(SDK 기본 순서). 키를 설정에 두지 않는다. */
@Configuration
@EnableConfigurationProperties(S3Properties.class)
public class S3Config {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(15);

    @Bean
    public S3Client s3Client(S3Properties properties) {
        return S3Client.builder()
            .region(Region.of(properties.getRegion()))
            .httpClientBuilder(UrlConnectionHttpClient.builder()
                .connectionTimeout(CONNECT_TIMEOUT)
                .socketTimeout(READ_TIMEOUT))
            .build();
    }
}
