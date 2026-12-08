package com.quantlime.infra.upbit.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * GET /v1/ticker 응답 원소 하나. Upbit는 인증이 필요 없는 공개 REST API지만
 * JSON 필드가 snake_case라 필요한 두 필드만 [JsonProperty]로 매핑하고
 * 나머지(52주 최고가 등)는 무시한다.
 *
 * 프로퍼티는 모두 non-null이다(2026-12 Kotlin 전환). Java record 시절에도 NullAway는 어노테이션 없는 필드를
 * non-null로 봤고 호출측(MarketIndexCache)도 null을 다루지 않았다 - 필드가 빠지면 예전엔 호출측 언박싱 NPE로,
 * 지금은 역직렬화 단계(jackson-module-kotlin)에서 실패해 UPBIT_000이 된다. 어느 쪽이든 이전 캐시로 폴백한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class UpbitTicker(
    val market: String,
    @JsonProperty("trade_price") val tradePrice: Long,
    @JsonProperty("signed_change_rate") val signedChangeRate: Double,
)
