package com.quantlime.videofeed.service;

import com.quantlime.common.exception.ExternalApiException;
import com.quantlime.common.exception.NotFoundException;
import com.quantlime.infra.python.dto.SummarizeApiResponse;
import com.quantlime.infra.python.exception.PythonEngineErrorCode;
import com.quantlime.videofeed.domain.Transcript;
import com.quantlime.videofeed.domain.Video;
import com.quantlime.videofeed.domain.VideoStatus;
import com.quantlime.videofeed.exception.VideoFeedErrorCode;
import com.quantlime.videofeed.implement.SummaryAppender;
import com.quantlime.videofeed.implement.SummaryGenerator;
import com.quantlime.videofeed.implement.TranscriptReader;
import com.quantlime.videofeed.implement.VideoReader;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 영상 한 건의 AI 요약 생성을 실제로 수행한다(2026-09-14, Kafka 이벤트화로
 * {@code SummaryCollectionFacade}에서 분리) - {@link TranscriptProcessingService}와
 * 동일한 패턴. {@code event} 모듈의 {@code SummarizeRequestConsumer}가
 * {@code video.transcribed} 메시지를 받을 때마다 이 메서드를 호출한다.
 *
 * <p>Gemini 일일 예산이 소진돼 호출하지 않은 영상은 실패로 세지도, 다시 던지지도 않는다. 예산은 자정에야
 * 돌아와 몇 분 뒤 재시도로는 풀리지 않는데, 실패로 세면 재시도 횟수를 다 써 다음 날 재발행 대상에서도
 * 빠진다(2026-12-22 운영에서 9건이 이렇게 멈췄다). 상태를 그대로 두면 다음 기동 캐치업이 다시 발행한다.
 *
 * <p>Gemini 과부하나 호출 차단(서킷 등) 같은 일시 오류는 다시 던져 몇 분 안의 재시도는 받되 실패로 세지 않는다.
 * 과부하가 몇 분만 이어져도 재시도 횟수가 다 차서 멈췄다(2026-12-23 운영 2건).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SummaryProcessingService {

    private final VideoReader videoReader;
    private final TranscriptReader transcriptReader;
    private final SummaryGenerator summaryGenerator;
    private final SummaryAppender summaryAppender;

    public void processVideo(Long videoId) {
        Video video = videoReader.findByIdWithChannel(videoId).orElse(null);
        if (video == null) {
            log.warn("요약 처리 대상 영상을 찾을 수 없음(삭제됐을 수 있음) - 스킵: videoId={}", videoId);
            return;
        }
        if (video.getStatus() == VideoStatus.SUMMARIZED) {
            log.debug("이미 요약된 영상 - 중복 이벤트 스킵: videoId={}", videoId);
            return;
        }
        try {
            Transcript transcript = transcriptReader.findByVideo(video)
                .orElseThrow(() -> new NotFoundException(VideoFeedErrorCode.NOT_FOUND_TRANSCRIPT));
            SummarizeApiResponse response = summaryGenerator.generate(video, transcript);
            summaryAppender.persistResult(video.getId(), response);
        } catch (DataIntegrityViolationException e) {
            // TranscriptProcessingService와 동일한 이유(uk_summary 유니크 제약) -
            // 재시도 경합으로 이미 성공한 결과를 markSummarizeFailed로 덮어써
            // SUMMARIZED 상태를 FAILED로 되돌리지 않도록 조용히 스킵한다.
            log.info("AI 요약: 저장 시점에 이미 처리됨(경합) - 스킵: videoId={}", video.getId());
        } catch (Exception e) {
            if (isDailyQuotaExceeded(e)) {
                log.warn("Gemini 일일 예산이 소진돼 AI 요약을 미룸: videoId={}", video.getId());
                return;
            }
            if (isTransient(e)) {
                log.warn("일시 오류로 AI 요약을 만들지 못함(실패로 세지 않음): videoId={}, reason={}",
                    video.getId(), e.getMessage());
                throw e;
            }
            log.error("AI 요약 생성 실패: videoId={}, title={}, reason={}",
                video.getId(), video.getTitle(), e.getMessage(), e);
            summaryAppender.markSummarizeFailed(video.getId(), e.getMessage());
            throw e;
        }
    }

    private boolean isDailyQuotaExceeded(Exception e) {
        return hasCode(e, PythonEngineErrorCode.SUMMARY_DAILY_QUOTA_EXCEEDED);
    }

    private boolean isTransient(Exception e) {
        return e instanceof CallNotPermittedException
            || e instanceof RequestNotPermitted
            || e instanceof BulkheadFullException
            || hasCode(e, PythonEngineErrorCode.SUMMARY_MODEL_OVERLOADED)
            || hasCode(e, PythonEngineErrorCode.SUMMARY_RATE_LIMIT_EXCEEDED);
    }

    private boolean hasCode(Exception e, PythonEngineErrorCode errorCode) {
        return e instanceof ExternalApiException externalApiException
            && errorCode.getCode().equals(externalApiException.getCode());
    }
}
