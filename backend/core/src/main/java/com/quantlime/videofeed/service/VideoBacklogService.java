package com.quantlime.videofeed.service;

import com.quantlime.videofeed.domain.Video;
import com.quantlime.videofeed.domain.VideoStatus;
import com.quantlime.videofeed.dto.response.BacklogVideoResponse;
import com.quantlime.videofeed.implement.VideoReader;
import com.quantlime.videofeed.monitor.TranscriptBacklogMonitor;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 관리자 영상 수집 화면의 밀린 영상 목록 - 자막 대기, 요약 대기, 실패. */
@Service
@RequiredArgsConstructor
public class VideoBacklogService {

    static final int MAX_VIDEOS = 50;

    private static final List<VideoStatus> BACKLOG_STATUSES =
        List.of(VideoStatus.SELECTED, VideoStatus.TRANSCRIBED, VideoStatus.FAILED);

    private final VideoReader videoReader;
    private final TranscriptBacklogMonitor transcriptBacklogMonitor;

    @Transactional(readOnly = true)
    public List<BacklogVideoResponse> getBacklog() {
        Set<Long> overdueIds = Set.copyOf(transcriptBacklogMonitor.findOverdueIds());
        return videoReader.findRecentWithChannel(BACKLOG_STATUSES, MAX_VIDEOS).stream()
            .map(video -> toResponse(video, overdueIds.contains(video.getId())))
            .toList();
    }

    private static BacklogVideoResponse toResponse(Video video, boolean overdue) {
        return new BacklogVideoResponse(video.getId(), video.getExternalVideoId(), video.getTitle(),
            video.getChannel().getName(), video.getStatus().name(),
            video.getStatus() == VideoStatus.FAILED ? video.getFailReason() : null, video.getCreatedAt(), overdue);
    }
}
