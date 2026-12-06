package com.quantlime.infra.naver.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

/** GET {chartBaseUrl}/chart/domestic/index/{code}/minute 응답 배열의 원소 하나(분봉). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NaverIndexMinuteCandleResponse(
    String localDateTime,
    // 비공식 API라 필드 보장이 없어 래퍼로 받는다(기본형이면 Jackson 3가 누락·null을 파싱 실패로 처리)
    @Nullable Double currentPrice
) {
}
