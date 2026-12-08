package com.quantlime.infra.upbit

import org.springframework.boot.context.properties.ConfigurationProperties

/** 생성자가 하나라 생성자 바인딩된다(`@ConstructorBinding` 불필요). 기본값은 `application.yml`의 `UPBIT_BASE_URL` 폴백이 준다. */
@ConfigurationProperties(prefix = "upbit")
class UpbitApiProperties(
    val baseUrl: String,
)
