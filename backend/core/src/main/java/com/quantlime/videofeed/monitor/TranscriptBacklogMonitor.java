package com.quantlime.videofeed.monitor;

import com.quantlime.videofeed.domain.VideoStatus;
import com.quantlime.videofeed.implement.TranscriptReader;
import com.quantlime.videofeed.implement.VideoReader;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 자막 공급이 끊겼는지를 내보낸다. 운영은 자막을 직접 받지 않고 로컬 동기화를 기다리는데(TranscriptProcessingService 주석
 * 참고), 로컬 백엔드가 꺼져 있으면 영상이 SELECTED로 조용히 쌓이기만 한다. 에러도 DLT도 없어 2026-12-04에 끊긴 것을
 * 요약 목록이 다 비고 나서 12-22에야 알았다.
 *
 * <p>{@value #WAITING}은 <b>마지막 자막이 들어온 뒤에</b> 수집됐고 {@link #WAIT_LIMIT}을 넘긴 영상만 센다. 단순히 오래된
 * SELECTED를 세면 자막이 아예 없는 영상이 보존 기간(14일) 내내 남아, 동기화를 다시 해도 알림이 풀리지 않는다.
 *
 * <p>첫 수집 전엔 NaN이라 알림 비교식이 거짓이고, 조회에 실패하면 이전 값을 유지한다.
 */
@Slf4j
@Component
public class TranscriptBacklogMonitor {

    static final String WAITING = "quantlime.videofeed.transcript.waiting.videos";
    static final Duration WAIT_LIMIT = Duration.ofHours(24);

    private static final List<VideoStatus> WAITING_STATUSES = List.of(VideoStatus.SELECTED, VideoStatus.FAILED);
    // 저장된 자막이 하나도 없을 때의 하한 - 기다리는 영상 전부가 대상이 된다
    private static final LocalDateTime NO_TRANSCRIPT_YET = LocalDateTime.of(1970, 1, 1, 0, 0);

    private final VideoReader videoReader;
    private final TranscriptReader transcriptReader;
    private final Clock clock;
    private volatile double waitingVideos = Double.NaN;

    public TranscriptBacklogMonitor(VideoReader videoReader, TranscriptReader transcriptReader,
                                    MeterRegistry meterRegistry, Clock clock) {
        this.videoReader = videoReader;
        this.transcriptReader = transcriptReader;
        this.clock = clock;
        Gauge.builder(WAITING, this, monitor -> monitor.waitingVideos)
            .description("마지막 자막 입수 뒤에 수집돼 24시간 넘게 자막을 기다리는 선별 영상 수")
            .register(meterRegistry);
    }

    @Scheduled(fixedDelay = 600_000, initialDelay = 60_000)
    public void refresh() {
        try {
            waitingVideos = countOverdue();
        } catch (RuntimeException e) {
            log.warn("자막 대기 영상 수 수집 실패(이전 값을 유지): error={}", e.getMessage());
        }
    }

    public long countOverdue() {
        return findOverdueIds().size();
    }

    /** 지금 DB 기준으로 24시간 넘게 자막을 기다리는 영상(기준은 클래스 주석). 관리자 화면의 건수·목록이 알림과 같은 값을 쓰게 한다. */
    public List<Long> findOverdueIds() {
        LocalDateTime lastTranscriptAt = transcriptReader.findLatestCreatedAt().orElse(NO_TRANSCRIPT_YET);
        return videoReader.findIdsWithoutTranscriptCreatedBetween(
            WAITING_STATUSES, lastTranscriptAt, LocalDateTime.now(clock).minus(WAIT_LIMIT));
    }
}
