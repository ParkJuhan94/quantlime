package com.quantlime.batch.score;

/**
 * 스코어 재구성 Job이 COMPLETED로 끝났다는 batch 모듈 내부 이벤트. {@link ScoreRebuildJobConfig}가 발행하고
 * {@link MarketRefreshAfterRebuildTrigger}가 받아 전종목 갱신을 이어서 시작한다. Job 정의가 런처를 직접 알면
 * 런처 → Job 목록 → 이 Job → 런처로 빈 순환이 생겨 이벤트로 끊는다.
 */
public record ScoreRebuildCompletedEvent(long executionId) {
}
