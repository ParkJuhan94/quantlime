package com.quantlime.videofeed.implement;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.infra.python.PythonEngineClient;
import com.quantlime.infra.python.dto.TranscribeApiRequest;
import com.quantlime.infra.python.dto.TranscribeApiResponse;
import com.quantlime.infra.python.exception.PythonEngineErrorCode;
import com.quantlime.videofeed.domain.Video;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 영상 한 건의 자막을 퀀트 엔진(youtube-transcript-api)에 요청하는 구현 레이어
 * (Implementation). 실패 예외는 그대로 던진다(Kafka {@code @RetryableTopic}이 재시도
 * 여부를 판단하므로). 저장은 {@link TranscriptAppender}.
 *
 * <p>유튜브가 IP를 차단한 경우만 예외가 아니라 빈 값이다 - 영상 탓이 아니고 재시도하면 차단만 길어지므로,
 * {@link TranscriptFetchThrottle}에 표시해 이후 요청도 멈춘다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TranscriptFetcher {

    private final PythonEngineClient pythonEngineClient;
    private final TranscriptFetchThrottle transcriptFetchThrottle;

    /** 자막을 조회한다. 유튜브 차단으로 받지 않았으면 빈 값을 돌려준다. */
    public Optional<TranscribeApiResponse> fetch(Video video) {
        if (!transcriptFetchThrottle.tryAcquire()) {
            return Optional.empty();
        }
        try {
            return Optional.of(
                pythonEngineClient.fetchTranscript(new TranscribeApiRequest(video.getExternalVideoId())));
        } catch (ExternalApiException e) {
            if (!PythonEngineErrorCode.TRANSCRIPT_BLOCKED.getCode().equals(e.getCode())) {
                throw e;
            }
            transcriptFetchThrottle.markBlocked();
            log.warn("유튜브가 자막 요청을 차단해 수집을 멈춤: 대기={}시간, videoId={}",
                TranscriptFetchThrottle.BLOCK_COOLDOWN.toHours(), video.getId());
            return Optional.empty();
        }
    }
}
