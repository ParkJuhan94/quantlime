package com.quantlime.batch.market;

import org.springframework.batch.core.BatchStatus;

/**
 * 가격·스코어 배제 그룹의 Job(스코어 재구성, 전종목 갱신, 가격 재확정, 정규장 종가 확정)이 상태와 무관하게 끝났다는 batch 모듈 내부 이벤트.
 * {@link PriceScoreJobFinishedPublisher}가 발행하고 {@link MarketRefreshAfterPriceJobTrigger}가 받아, 15:36 갱신이 이 Job들
 * 때문에 건너뛰어졌다면 이어서 시작한다. Job 정의가 런처를 직접 알면 빈 순환이 생겨 이벤트로 끊는다.
 */
public record PriceScoreJobFinishedEvent(String jobName, long executionId, BatchStatus status) {
}
