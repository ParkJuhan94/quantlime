package com.quantlime.videofeed.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * 삭제한 유튜브 수집이 쓰던 채널별 필터 설정. channel.filter_config가 NOT NULL이고 이미 저장된 행이 있어 형식만 남긴다.
 */
public record ChannelFilterConfig(
    @JsonProperty("min_duration_sec") int minDurationSec,
    @JsonProperty("velocity_multiplier") double velocityMultiplier,
    @JsonProperty("max_per_run") int maxPerRun,
    @JsonProperty("title_exclude") List<String> titleExclude,
    @JsonProperty("title_include") List<String> titleInclude
) {

    @JsonCreator
    public ChannelFilterConfig {
        titleExclude = titleExclude == null ? List.of() : titleExclude;
        titleInclude = titleInclude == null ? List.of() : titleInclude;
    }

    public static ChannelFilterConfig unusedForNonYoutube() {
        return new ChannelFilterConfig(0, 0.0, 0, List.of(), List.of());
    }
}
