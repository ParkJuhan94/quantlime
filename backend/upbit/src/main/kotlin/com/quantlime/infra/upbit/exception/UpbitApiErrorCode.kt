package com.quantlime.infra.upbit.exception

import com.quantlime.common.exception.ErrorCode

/**
 * `ErrorCode`는 Java getter 인터페이스(`getMessage()`/`getCode()`)라 Kotlin 프로퍼티(`override val message`)로는
 * 구현할 수 없다 - Kotlin은 Java getter를 프로퍼티로 오버라이드하지 못해 "overrides nothing"으로 컴파일이 실패한다
 * (KT-6653, 2026-12 Kotlin 2.3.21에서 확인). 값은 private 프로퍼티로 두고 getter를 함수로 오버라이드한다.
 */
enum class UpbitApiErrorCode(
    private val message: String,
    private val code: String,
) : ErrorCode {
    TICKER_INQUIRY_FAILED("Upbit API 시세 조회에 실패했습니다.", "UPBIT_000"),
    CANDLE_INQUIRY_FAILED("Upbit API 캔들 조회에 실패했습니다.", "UPBIT_001"),
    ;

    override fun getMessage(): String = message

    override fun getCode(): String = code
}
