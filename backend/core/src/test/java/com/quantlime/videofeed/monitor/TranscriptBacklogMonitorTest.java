package com.quantlime.videofeed.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.quantlime.common.config.ClockConfig;
import com.quantlime.support.DataJpaTestSupport;
import com.quantlime.videofeed.domain.Channel;
import com.quantlime.videofeed.domain.ChannelFilterConfig;
import com.quantlime.videofeed.domain.Platform;
import com.quantlime.videofeed.domain.Transcript;
import com.quantlime.videofeed.domain.Video;
import com.quantlime.videofeed.dto.response.BacklogVideoResponse;
import com.quantlime.videofeed.implement.TranscriptReader;
import com.quantlime.videofeed.implement.VideoReader;
import com.quantlime.videofeed.repository.ChannelRepository;
import com.quantlime.videofeed.repository.TranscriptRepository;
import com.quantlime.videofeed.repository.VideoRepository;
import com.quantlime.videofeed.service.VideoBacklogService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/** 대기 판정이 상태·자막 존재·수집 시각을 함께 보는 쿼리라 실제 MySQL로 확인한다. */
@Tag("integration")
class TranscriptBacklogMonitorTest extends DataJpaTestSupport {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 12, 0);

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    private VideoRepository videoRepository;

    @Autowired
    private TranscriptRepository transcriptRepository;

    @Autowired
    private TestEntityManager entityManager;

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final Clock clock = Clock.fixed(NOW.atZone(ClockConfig.KST).toInstant(), ClockConfig.KST);
    private TranscriptBacklogMonitor monitor;
    private Channel channel;

    @BeforeEach
    void setUp() {
        monitor = new TranscriptBacklogMonitor(
            new VideoReader(videoRepository), new TranscriptReader(transcriptRepository), meterRegistry, clock);
        channel = channelRepository.save(Channel.of(Platform.YOUTUBE, "UC-backlog", "UU-backlog", "테스트 채널", 10,
            new ChannelFilterConfig(180, 1.5, 5, List.of(), List.of())));
    }

    @Test
    @DisplayName("[자막이 하나도 없으면 24시간을 넘긴 SELECTED·FAILED만 세고 하루가 안 된 영상과 걸러진 영상은 뺀다]")
    void refresh_noTranscript_countsOnlyOverdueSelectedOrFailed() {
        // given
        seedVideo("selected-old", NOW.minusHours(25), Video::markSelected);
        seedVideo("failed-old", NOW.minusDays(5), video -> video.markFailed("자막 없음"));
        seedVideo("selected-new", NOW.minusHours(23), Video::markSelected);
        seedVideo("filtered-old", NOW.minusDays(5), Video::markFilteredOut);

        // when
        monitor.refresh();

        // then
        assertThat(gauge()).isEqualTo(2);
    }

    @Test
    @DisplayName("[동기화 뒤에도 자막 없이 남은 옛 영상은 세지 않고, 그 뒤에 수집된 영상만 다시 센다]")
    void refresh_afterSync_ignoresVideosOlderThanLastTranscript() {
        // given
        seedVideo("no-caption", NOW.minusDays(6), Video::markSelected);
        Video synced = seedVideo("synced", NOW.minusDays(6), Video::markTranscribed);
        seedTranscript(synced, NOW.minusDays(5));
        monitor.refresh();
        assertThat(gauge()).isZero();

        // when - 동기화가 다시 끊긴 뒤 새 영상이 하루를 넘긴다
        seedVideo("after-sync", NOW.minusDays(2), Video::markSelected);
        monitor.refresh();

        // then
        assertThat(gauge()).isEqualTo(1);
    }

    @Test
    @DisplayName("[자막은 있는데 요약에서 실패한 FAILED 영상은 자막 대기로 세지 않는다]")
    void refresh_summaryFailure_isNotTranscriptBacklog() {
        // given
        Video older = seedVideo("older", NOW.minusDays(6), Video::markTranscribed);
        seedTranscript(older, NOW.minusDays(4));
        Video summaryFailed = seedVideo("summary-failed", NOW.minusDays(3), video -> video.markFailed("요약 실패"));
        seedTranscript(summaryFailed, NOW.minusDays(5));

        // when
        monitor.refresh();

        // then
        assertThat(gauge()).isZero();
    }

    @Test
    @DisplayName("[첫 수집 전엔 NaN이고 조회가 실패하면 예외 없이 이전 값을 유지한다]")
    void refresh_failure_keepsPreviousValue() {
        // given
        VideoReader videoReader = mock(VideoReader.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        TranscriptBacklogMonitor failing = new TranscriptBacklogMonitor(
            videoReader, new TranscriptReader(transcriptRepository), registry, clock);
        assertThat(registry.get(TranscriptBacklogMonitor.WAITING).gauge().value()).isNaN();
        given(videoReader.findIdsWithoutTranscriptCreatedBetween(anyList(), any(), any()))
            .willReturn(List.of(1L, 2L, 3L)).willThrow(new IllegalStateException("db down"));

        // when
        failing.refresh();
        failing.refresh();

        // then
        assertThat(registry.get(TranscriptBacklogMonitor.WAITING).gauge().value()).isEqualTo(3);
    }

    @Test
    @DisplayName("[밀린 영상 목록은 자막·요약 대기와 실패만 최근 수집순으로 주고, 24시간 초과 표시는 지표와 같은 영상에 붙는다]")
    void backlog_marksSameVideosAsGauge() {
        // given
        Video overdue = seedVideo("selected-old", NOW.minusHours(25), Video::markSelected);
        Video fresh = seedVideo("selected-new", NOW.minusHours(1), Video::markSelected);
        Video failed = seedVideo("failed-new", NOW.minusHours(2), video -> video.markFailed("자막 없음"));
        seedVideo("filtered", NOW.minusHours(3), Video::markFilteredOut);
        entityManager.clear();

        // when
        List<BacklogVideoResponse> backlog =
            new VideoBacklogService(new VideoReader(videoRepository), monitor).getBacklog();

        // then
        assertThat(backlog).extracting(BacklogVideoResponse::videoId, BacklogVideoResponse::status,
                BacklogVideoResponse::failReason, BacklogVideoResponse::overdue)
            .containsExactly(tuple(fresh.getId(), "SELECTED", null, false),
                tuple(failed.getId(), "FAILED", "자막 없음", false),
                tuple(overdue.getId(), "SELECTED", null, true));
        assertThat(monitor.countOverdue()).isEqualTo(1);
    }

    private double gauge() {
        return meterRegistry.get(TranscriptBacklogMonitor.WAITING).gauge().value();
    }

    private Video seedVideo(String externalVideoId, LocalDateTime createdAt, Consumer<Video> status) {
        Video video = Video.of(channel, externalVideoId, "제목", createdAt, 300, 100L, createdAt);
        status.accept(video);
        videoRepository.saveAndFlush(video);
        overwriteCreatedAt("video", "video_id", video.getId(), createdAt);
        return video;
    }

    private void seedTranscript(Video video, LocalDateTime createdAt) {
        Transcript transcript = transcriptRepository.saveAndFlush(
            Transcript.of(video, "youtube_auto_caption", "ko", "자막", 2));
        overwriteCreatedAt("transcript", "transcript_id", transcript.getId(), createdAt);
    }

    // created_at은 감사 필드라 저장 시각으로 채워진다 - 과거 수집분을 만들려고 DB에서 직접 바꾼다
    private void overwriteCreatedAt(String table, String idColumn, Long id, LocalDateTime createdAt) {
        entityManager.getEntityManager()
            .createNativeQuery("update " + table + " set created_at = :createdAt where " + idColumn + " = :id")
            .setParameter("createdAt", createdAt).setParameter("id", id).executeUpdate();
    }
}
