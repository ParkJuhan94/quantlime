package com.quantlime.videofeed.dto;

import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

public record CollectedVideo(
    String externalVideoId,
    String title,
    LocalDateTime publishedAt,
    @Nullable Integer durationSec,
    @Nullable Long viewCount
) {
}
