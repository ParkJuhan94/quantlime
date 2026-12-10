package com.quantlime.batch.common;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 배치를 시작할 수 없는 상태(이미 실행 중, 메타 테이블 누락, 재시작 불가 상태)일 때 던진다. 삭제 단계가 있는 Job은 거부 시점이 실행 전이어야
 * 하므로 모든 거부는 Job을 시작하기 전에 일어난다.
 *
 * <p>예외 메시지에는 Job 이름·executionId·내부 오류 같은 로그용 정보가 들어가므로 응답에 쓰지 않는다. 관리자 응답(409)은
 * {@link Reason#getUserMessage()}의 고정 문구를 쓴다 - 요청값을 응답에 되돌려 쓰지 않기 위함이다(CodeQL 반사형 XSS, 2026-12-10).
 */
@Getter
public class BatchLaunchRejectedException extends RuntimeException {

    @Getter
    @RequiredArgsConstructor
    public enum Reason {
        RUNNING("이미 실행 중인 배치가 있어 시작하지 않았습니다. 배치 실행 이력에서 끝난 뒤 다시 시도하세요."),
        NOT_RESTARTABLE("실패하거나 중단된 실행만 이어서 실행할 수 있습니다. 배치 실행 이력에서 상태를 확인하세요."),
        UNAVAILABLE("배치를 시작할 수 없습니다. 서버 로그를 확인하세요.");

        private final String userMessage;
    }

    private final Reason reason;

    public BatchLaunchRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public BatchLaunchRejectedException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }
}
