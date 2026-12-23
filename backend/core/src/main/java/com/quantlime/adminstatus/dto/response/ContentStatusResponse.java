package com.quantlime.adminstatus.dto.response;

import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

/** 운영 상태 - 텔레그램 처리와 AI 호출 한도. */
public record ContentStatusResponse(TelegramStatusSummary telegram, GeminiQuota gemini) {

    /**
     * 오늘 텔레그램 다이제스트 현황.
     *
     * @param lastDigestAt 오늘자 다이제스트가 마지막으로 만들어지거나 갱신된 시각. 오늘 것이 없으면 null
     */
    public record TelegramStatusSummary(
        long enabledChannels,
        long digestedChannels,
        @Nullable LocalDateTime lastDigestAt,
        @Nullable LocalDateTime lastCollectedAt) {
    }

    public record GeminiQuota(int used, int budget) {
    }
}
