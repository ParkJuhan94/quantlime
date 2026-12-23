package com.quantlime.adminstatus.dto.response;

import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

/** 운영 상태 - 영상·텔레그램 처리와 AI 호출 한도. */
public record ContentStatusResponse(VideoStatusSummary video, TelegramStatusSummary telegram, GeminiQuota gemini) {

    /**
     * 영상 처리 단계별 건수.
     *
     * @param overdueTranscript 24시간 넘게 자막을 기다리는 영상 수(Grafana 알림과 같은 기준)
     * @param lastCollectedAt   켜져 있는 채널 중 가장 최근 수집 시각
     */
    public record VideoStatusSummary(
        long waitingTranscript,
        long overdueTranscript,
        long waitingSummary,
        long failed,
        @Nullable LocalDateTime lastCollectedAt) {
    }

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
