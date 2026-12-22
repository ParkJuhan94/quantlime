package com.quantlime.common.resilience;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.infra.python.exception.PythonEngineErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

@Tag("unit")
class PythonEngineFailurePredicateTest {

    private final PythonEngineFailurePredicate predicate = new PythonEngineFailurePredicate();

    @ParameterizedTest
    @EnumSource(value = PythonEngineErrorCode.class,
        names = {"SUMMARY_RATE_LIMIT_EXCEEDED", "SUMMARY_DAILY_QUOTA_EXCEEDED"})
    @DisplayName("[Gemini 분당 한도와 일일 예산 소진은 서킷의 실패로 세지 않는다]")
    void test_selfImposedThrottle_isNotFailure(PythonEngineErrorCode errorCode) {
        assertThat(predicate.test(new ExternalApiException(errorCode))).isFalse();
    }

    @Test
    @DisplayName("[요약 생성 자체의 실패는 서킷의 실패로 센다]")
    void test_generationFailure_isFailure() {
        assertThat(predicate.test(new ExternalApiException(PythonEngineErrorCode.SUMMARY_GENERATION_FAILED))).isTrue();
    }
}
