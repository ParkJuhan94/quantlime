package com.quantlime.infra.toss.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.lang.Nullable;

// expires_in은 OAuth 2.0(RFC 6749 5.1)에서 권장일 뿐 필수가 아니라 래퍼로 받는다. 기본형이면 Jackson 3가
// 누락·null을 파싱 실패로 처리해(FAIL_ON_NULL_FOR_PRIMITIVES 기본 true) 토큰 발급 전체가 실패한다.
public record TossTokenResponse(
    @JsonProperty("access_token") String accessToken,
    @JsonProperty("token_type") String tokenType,
    @JsonProperty("expires_in") @Nullable Long expiresIn
) {
}
