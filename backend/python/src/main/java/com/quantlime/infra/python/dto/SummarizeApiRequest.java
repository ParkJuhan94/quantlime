package com.quantlime.infra.python.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SummarizeApiRequest(
    @JsonProperty("channel_name") String channelName,
    @JsonProperty("content") String content
) {
}
