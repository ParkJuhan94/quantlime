package com.quantlime.infra.python.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

public record TranscribeApiResponse(
    boolean available,
    String source,
    String lang,
    String content,
    @JsonProperty("char_count") Integer charCount,
    @Nullable String reason
) {
}
