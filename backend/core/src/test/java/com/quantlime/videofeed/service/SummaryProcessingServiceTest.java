package com.quantlime.videofeed.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.infra.python.PythonEngineClient;
import com.quantlime.infra.python.dto.SummarizeApiRequest;
import com.quantlime.infra.python.dto.SummarizeApiResponse;
import com.quantlime.infra.python.exception.PythonEngineErrorCode;
import com.quantlime.videofeed.domain.Channel;
import com.quantlime.videofeed.domain.ChannelFilterConfig;
import com.quantlime.videofeed.domain.Platform;
import com.quantlime.videofeed.domain.Transcript;
import com.quantlime.videofeed.domain.Video;
import com.quantlime.videofeed.implement.SummaryAppender;
import com.quantlime.videofeed.implement.SummaryGenerator;
import com.quantlime.videofeed.implement.TranscriptReader;
import com.quantlime.videofeed.implement.VideoReader;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class SummaryProcessingServiceTest {

    @Mock
    private VideoReader videoReader;

    @Mock
    private TranscriptReader transcriptReader;

    @Mock
    private PythonEngineClient pythonEngineClient;

    @Mock
    private SummaryAppender summaryAppender;

    private SummaryProcessingService summaryProcessingService;

    // 대상 선정·저장(service)과 외부 호출(implement)을 함께 검증한다 - 외부 클라이언트만 mock.
    @BeforeEach
    void setUpService() {
        summaryProcessingService = new SummaryProcessingService(
            videoReader, transcriptReader, new SummaryGenerator(pythonEngineClient), summaryAppender);
    }

    private Video videoOf(Long id, String title) {
        Channel channel = Channel.of(Platform.YOUTUBE, "UCtest", "UUtest", "테스트 채널", 10,
            new ChannelFilterConfig(180, 1.5, 5, List.of(), List.of()));
        Video video = Video.of(channel, "vid-" + id, title, LocalDateTime.now(), 300, 100L, LocalDateTime.now());
        ReflectionTestUtils.setField(video, "id", id);
        return video;
    }

    private Transcript transcriptOf(Video video, String content) {
        return Transcript.of(video, "youtube_auto_caption", "ko", content, content.length());
    }

    @Test
    @DisplayName("[요약 생성 성공 시 결과를 영속화한다]")
    void processVideo_success_persistsResult() {
        // given
        Video video = videoOf(1L, "제목1");
        given(videoReader.findByIdWithChannel(1L)).willReturn(Optional.of(video));
        given(transcriptReader.findByVideo(video)).willReturn(Optional.of(transcriptOf(video, "자막 내용")));
        SummarizeApiResponse response = new SummarizeApiResponse(
            "요약", List.of(), List.of(), List.of(), "고지", "gemini-3.5-flash-lite", 100, 50);
        given(pythonEngineClient.summarize(new SummarizeApiRequest("제목1", "테스트 채널", "자막 내용")))
            .willReturn(response);

        // when
        summaryProcessingService.processVideo(1L);

        // then
        verify(summaryAppender).persistResult(1L, response);
    }

    @Test
    @DisplayName("[실패 시 markSummarizeFailed를 호출하고 예외를 다시 던진다(RetryableTopic이 재시도를 판단해야 하므로)]")
    void processVideo_failure_marksFailedAndRethrows() {
        // given
        Video video = videoOf(1L, "제목1");
        given(videoReader.findByIdWithChannel(1L)).willReturn(Optional.of(video));
        given(transcriptReader.findByVideo(video)).willReturn(Optional.of(transcriptOf(video, "자막 내용")));
        given(pythonEngineClient.summarize(any()))
            .willThrow(new ExternalApiException(PythonEngineErrorCode.SUMMARY_GENERATION_FAILED));

        // when / then
        assertThatThrownBy(() -> summaryProcessingService.processVideo(1L))
            .isInstanceOf(ExternalApiException.class);
        verify(summaryAppender).markSummarizeFailed(eq(1L), any());
    }

    static Stream<RuntimeException> transientFailures() {
        return Stream.of(
            new ExternalApiException(PythonEngineErrorCode.SUMMARY_MODEL_OVERLOADED),
            new ExternalApiException(PythonEngineErrorCode.SUMMARY_RATE_LIMIT_EXCEEDED),
            CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults("test")),
            RequestNotPermitted.createRequestNotPermitted(RateLimiter.ofDefaults("test")),
            BulkheadFullException.createBulkheadFullException(Bulkhead.ofDefaults("test")));
    }

    @ParameterizedTest
    @MethodSource("transientFailures")
    @DisplayName("[일시 오류는 다시 던져 재시도는 받되 실패로 세지 않는다]")
    void processVideo_transientFailure_rethrowsWithoutCounting(RuntimeException failure) {
        // given
        Video video = videoOf(1L, "제목1");
        given(videoReader.findByIdWithChannel(1L)).willReturn(Optional.of(video));
        given(transcriptReader.findByVideo(video)).willReturn(Optional.of(transcriptOf(video, "자막 내용")));
        given(pythonEngineClient.summarize(any())).willThrow(failure);

        // when / then
        assertThatThrownBy(() -> summaryProcessingService.processVideo(1L)).isSameAs(failure);
        verifyNoInteractions(summaryAppender);
    }

    @Test
    @DisplayName("[Gemini 일일 예산이 소진돼 호출하지 않았으면 실패로 세지 않고 예외도 던지지 않는다]")
    void processVideo_dailyQuotaExceeded_leavesVideoUntouched() {
        // given
        Video video = videoOf(1L, "제목1");
        given(videoReader.findByIdWithChannel(1L)).willReturn(Optional.of(video));
        given(transcriptReader.findByVideo(video)).willReturn(Optional.of(transcriptOf(video, "자막 내용")));
        given(pythonEngineClient.summarize(any()))
            .willThrow(new ExternalApiException(PythonEngineErrorCode.SUMMARY_DAILY_QUOTA_EXCEEDED));

        // when
        summaryProcessingService.processVideo(1L);

        // then: 재시도 횟수를 쓰면 다음 날 재발행 대상에서 빠진다
        verifyNoInteractions(summaryAppender);
    }

    @Test
    @DisplayName("[저장 시점에 재시도 경합으로 유니크 제약에 걸리면 FAILED로 덮어쓰지 않고 조용히 스킵한다]")
    void processVideo_persistRace_doesNotMarkFailed() {
        // given
        Video video = videoOf(1L, "제목1");
        given(videoReader.findByIdWithChannel(1L)).willReturn(Optional.of(video));
        given(transcriptReader.findByVideo(video)).willReturn(Optional.of(transcriptOf(video, "자막 내용")));
        SummarizeApiResponse response = new SummarizeApiResponse(
            "요약", List.of(), List.of(), List.of(), "고지", "gemini-3.5-flash-lite", 100, 50);
        given(pythonEngineClient.summarize(any())).willReturn(response);
        willThrow(new DataIntegrityViolationException("uk_summary"))
            .given(summaryAppender).persistResult(1L, response);

        // when
        summaryProcessingService.processVideo(1L);

        // then: 먼저 성공한 쪽의 SUMMARIZED를 FAILED로 되돌리면 안 된다
        verify(summaryAppender, never()).markSummarizeFailed(any(), any());
    }

    @Test
    @DisplayName("[이미 요약이 끝난 영상은 중복 이벤트로 다시 들어와도 스킵한다]")
    void processVideo_alreadySummarized_skipsAsNoOp() {
        // given
        Video video = videoOf(1L, "제목1");
        video.markTranscribed();
        video.markSummarized();
        given(videoReader.findByIdWithChannel(1L)).willReturn(Optional.of(video));

        // when
        summaryProcessingService.processVideo(1L);

        // then
        verifyNoInteractions(pythonEngineClient);
        verifyNoInteractions(summaryAppender);
    }

    @Test
    @DisplayName("[영상이 이미 삭제된 경우(보존기간 정리 등) 아무 것도 하지 않는다]")
    void processVideo_videoNotFound_isNoOp() {
        // given
        given(videoReader.findByIdWithChannel(1L)).willReturn(Optional.empty());

        // when
        summaryProcessingService.processVideo(1L);

        // then
        verifyNoInteractions(pythonEngineClient);
        verifyNoInteractions(summaryAppender);
    }
}
