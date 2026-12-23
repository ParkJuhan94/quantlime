package com.quantlime.videofeed.dto.response;

import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

/**
 * 아직 요약까지 끝나지 않은 영상 한 건(관리자용).
 *
 * @param status      SELECTED(자막 대기), TRANSCRIBED(요약 대기), FAILED(실패) 중 하나
 * @param collectedAt 영상을 수집한 시각
 * @param overdue     24시간 넘게 자막을 기다리면 true(Grafana 알림과 같은 기준)
 */
public record BacklogVideoResponse(
    Long videoId,
    String externalVideoId,
    String title,
    String channelName,
    String status,
    @Nullable String failReason,
    LocalDateTime collectedAt,
    boolean overdue) {
}
