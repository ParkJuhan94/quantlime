package com.quantlime.infra.upbit

import com.quantlime.common.config.HttpClientFactorySupport
import java.time.Duration
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.client.RestClient

@Configuration
@EnableConfigurationProperties(UpbitApiProperties::class)
class UpbitApiConfig(
    private val properties: UpbitApiProperties,
) {

    @Bean
    fun upbitRestClient(): RestClient =
        RestClient.builder()
            .baseUrl(properties.baseUrl)
            .defaultHeader("accept", "application/json")
            .requestFactory(HttpClientFactorySupport.create(CONNECT_TIMEOUT, READ_TIMEOUT))
            .build()

    private companion object {
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(3)
        val READ_TIMEOUT: Duration = Duration.ofSeconds(5)
    }
}
