package com.quantlime.telegramfeed.dto;

import org.jspecify.annotations.Nullable;

public record TelegramDigestGenerateResult(
    String channelName,
    int sourcePostCount,
    boolean success,
    @Nullable String reason
) {

    public static TelegramDigestGenerateResult success(String channelName, int sourcePostCount) {
        return new TelegramDigestGenerateResult(channelName, sourcePostCount, true, null);
    }

    // 그날 SELECTED된 글이 하나도 없어 다이제스트를 만들 재료 자체가 없는
    // 정상 상황 - 실패가 아니라 스킵이다.
    public static TelegramDigestGenerateResult skipped(String channelName) {
        return new TelegramDigestGenerateResult(channelName, 0, true, "NO_ELIGIBLE_POSTS");
    }

    // Gemini 하루 예산이 없어 부르지 않았다 - 다음 회차가 다시 시도한다.
    public static TelegramDigestGenerateResult deferred(String channelName) {
        return new TelegramDigestGenerateResult(channelName, 0, false, "DAILY_QUOTA_EXCEEDED");
    }

    // failed() 팩토리는 제거됐다(2026-09-30, 카프카 다도메인 확장 Phase 4) -
    // 생성 실패를 이 DTO로 감싸 흡수하던 이전 동기 루프가 없어지고, 이제
    // TelegramDigestGenerationFacade.generateForChannel이 실패를 그대로
    // 던져 Kafka 재시도/DLT가 처리한다(success가 false인 것은 위 deferred뿐이다).
}
