package com.quantlime.expertopinion.exception;

import com.quantlime.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ExpertOpinionErrorCode implements ErrorCode {

    NOT_FOUND_EXPERT_OPINION("해당 날짜의 전문가 의견이 없습니다.", "EO_000"),
    INVALID_DOCUMENT("전문가 의견 파일의 형식이 올바르지 않습니다.", "EO_001");

    private final String message;
    private final String code;
}
