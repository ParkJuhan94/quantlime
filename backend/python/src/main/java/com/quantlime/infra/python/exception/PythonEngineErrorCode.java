package com.quantlime.infra.python.exception;

import com.quantlime.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum PythonEngineErrorCode implements ErrorCode {

    SCORE_CALCULATION_FAILED("퀀트 엔진 스코어 계산에 실패했습니다.", "PYE_000"),
    BACKTEST_CALCULATION_FAILED("퀀트 엔진 백테스트 계산에 실패했습니다.", "PYE_001"),
    CROSS_SECTIONAL_BACKTEST_FAILED("퀀트 엔진 횡단면 백테스트 계산에 실패했습니다.", "PYE_005"),
    TRANSCRIPT_FETCH_FAILED("퀀트 엔진 자막 조회에 실패했습니다.", "PYE_002"),
    SUMMARY_GENERATION_FAILED("퀀트 엔진 AI 요약 생성에 실패했습니다.", "PYE_003"),
    SUMMARY_RATE_LIMIT_EXCEEDED("퀀트 엔진 AI 요약 생성이 Gemini 무료 티어 요청 한도에 걸렸습니다.", "PYE_004"),
    SUMMARY_DAILY_QUOTA_EXCEEDED("Gemini 무료 티어 일일 예산을 소진해 quant-engine 호출을 생략했습니다.", "PYE_006"),
    CROSS_SECTION_NORMALIZATION_FAILED("퀀트 엔진 횡단면 백분위 정규화에 실패했습니다.", "PYE_007"),
    FLOW_SCORE_CALCULATION_FAILED("퀀트 엔진 수급 점수 계산에 실패했습니다.", "PYE_008"),
    TRANSCRIPT_BLOCKED("유튜브가 이 IP의 자막 요청을 차단했습니다.", "PYE_009"),
    SUMMARY_MODEL_OVERLOADED("Gemini 서버 과부하로 AI 요약을 생성하지 못했습니다.", "PYE_010");

    private final String message;
    private final String code;
}
