package com.quantlime.telegramfeed.dto;

import java.time.LocalDateTime;
import org.jspecify.annotations.Nullable;

public record CollectedTelegramPost(
    String externalPostId,
    long messageId,
    String content,
    LocalDateTime publishedAt,
    @Nullable Long viewCount,
    boolean hasMedia
) {

    public CollectedTelegramPost withContent(String newContent) {
        return new CollectedTelegramPost(externalPostId, messageId, newContent, publishedAt, viewCount, hasMedia);
    }
}
