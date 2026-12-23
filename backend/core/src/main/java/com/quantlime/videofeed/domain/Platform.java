package com.quantlime.videofeed.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum Platform {

    // 유튜브 수집은 없앴지만 예전 채널 행을 읽을 수 있게 남긴다.
    YOUTUBE("유튜브"),
    TELEGRAM("텔레그램");

    private final String label;
}
