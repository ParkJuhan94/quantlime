package com.quantlime.videofeed.controller;

import com.quantlime.common.exception.ValidationException;
import com.quantlime.infra.sync.dto.TranscriptImportRequest;
import com.quantlime.videofeed.dto.CollectResult;
import com.quantlime.videofeed.dto.TranscriptImportResult;
import com.quantlime.videofeed.dto.mapper.VideoFeedMapper;
import com.quantlime.videofeed.dto.response.BacklogVideoResponse;
import com.quantlime.videofeed.dto.response.ChannelResponse;
import com.quantlime.videofeed.exception.VideoFeedErrorCode;
import com.quantlime.videofeed.service.ChannelQueryService;
import com.quantlime.videofeed.service.ChannelVelocityInitializationService;
import com.quantlime.videofeed.service.FeedCollectionFacade;
import com.quantlime.videofeed.service.SummaryCollectionFacade;
import com.quantlime.videofeed.service.TranscriptCollectionFacade;
import com.quantlime.videofeed.service.TranscriptImportService;
import com.quantlime.videofeed.service.VideoBacklogService;
import com.quantlime.videofeed.service.VideoRetentionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * ROLE_ADMIN만 호출 가능(SecurityConfig의 /api/admin/** 매처 참고).
 * 정규 실행 경로는 FeedCollectionScheduler(하루 3회)이고, 이 엔드포인트는
 * 그 사이에 수동으로 즉시 실행하고 싶을 때 쓴다.
 */
@Tag(name = "피드 수집 관리자 API")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/feed")
public class FeedCollectionAdminController {

    private final FeedCollectionFacade feedCollectionFacade;
    private final ChannelVelocityInitializationService channelVelocityInitializationService;
    private final TranscriptCollectionFacade transcriptCollectionFacade;
    private final SummaryCollectionFacade summaryCollectionFacade;
    private final VideoRetentionService videoRetentionService;
    private final ChannelQueryService channelQueryService;
    private final TranscriptImportService transcriptImportService;
    private final VideoBacklogService videoBacklogService;

    @GetMapping("/channels")
    @Operation(summary = "채널 목록 조회",
        description = "시딩된 채널 전체(비활성 포함)를 우선순위 오름차순으로 조회한다. "
            + "channelId(velocity 초기화 트리거용 경로변수)를 DB 직접 조회 없이 확인하기 위한 용도")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<ChannelResponse>> channels() {
        return ResponseEntity.ok(channelQueryService.findAllOrderByPriority().stream()
            .map(VideoFeedMapper::toChannelResponse)
            .toList());
    }

    @GetMapping("/videos/backlog")
    @Operation(summary = "밀린 영상 목록 조회",
        description = "아직 요약까지 끝나지 않은 영상(자막 대기·요약 대기·실패)을 최근에 수집한 순서로 50개까지 조회한다. "
            + "overdue는 24시간 넘게 자막을 기다리는 영상이며 운영 상태의 건수와 기준이 같다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<BacklogVideoResponse>> backlog() {
        return ResponseEntity.ok(videoBacklogService.getBacklog());
    }

    @PostMapping("/collect")
    @Operation(summary = "전체 채널 영상 수집 수동 트리거",
        description = "채널별 수집→적재→필터링을 즉시 실행한다. 정규 스케줄러가 이미 실행 중이면 거절된다")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<CollectResult>> collect() {
        return ResponseEntity.ok(feedCollectionFacade.runAllExclusively()
            .orElseThrow(() -> new ValidationException(VideoFeedErrorCode.FEED_JOB_IN_PROGRESS)));
    }

    @PostMapping("/transcribe")
    @Operation(summary = "자막 수집 이벤트 재발행(수동 트리거)",
        description = "정규 경로는 영상이 SELECTED될 때 발행되는 실시간 Kafka 이벤트다(video.selected). "
            + "이 엔드포인트는 그 실시간 트리거를 놓쳤을 수 있는 SELECTED(+ 재시도 상한 이내 FAILED) "
            + "영상에 대해 이벤트를 다시 발행만 한다 - 실제 자막 조회는 비동기로 처리되므로 "
            + "이 응답은 처리 결과가 아니라 발행 건수다")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<Integer> transcribe() {
        return ResponseEntity.ok(transcriptCollectionFacade.publishBacklog());
    }

    @PostMapping("/summarize")
    @Operation(summary = "AI 요약 이벤트 재발행(수동 트리거)",
        description = "정규 경로는 영상이 TRANSCRIBED될 때 발행되는 실시간 Kafka 이벤트다(video.transcribed). "
            + "이 엔드포인트는 그 실시간 트리거를 놓쳤을 수 있는 TRANSCRIBED(+ 재시도 상한 이내 FAILED) "
            + "영상에 대해 이벤트를 다시 발행만 한다 - 응답은 처리 결과가 아니라 발행 건수다")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<Integer> summarize() {
        return ResponseEntity.ok(summaryCollectionFacade.publishBacklog());
    }

    @PostMapping("/channels/{channelId}/velocity/initialize")
    @Operation(summary = "채널 중앙값 업로드 속도 초기 산정", description = "최근 30개 업로드의 views/hours 중앙값을 계산해 저장한다")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<BigDecimal> initializeVelocity(@PathVariable Long channelId) {
        return ResponseEntity.ok(channelVelocityInitializationService.initializeMedianVelocity(channelId));
    }

    @PostMapping("/transcripts/import")
    @Operation(summary = "자막 수동 임포트(로컬 수집분 반영)",
        description = "youtube-transcript-api가 운영 서버 IP를 차단해 직접 자막 수집이 막힌 경우, "
            + "로컬에서 미리 수집한 자막을 externalVideoId로 매칭해 반영한다. 항목별로 "
            + "IMPORTED(반영됨)/ALREADY_DONE(이미 처리됨, 스킵)/NOT_FOUND(운영에 해당 영상 없음)/"
            + "INVALID_STATUS(자막을 받을 수 없는 상태)로 결과를 알려준다 - 같은 목록을 여러 번 "
            + "보내도 안전(멱등)하므로 로컬 DB 전량을 매번 그대로 보내도 된다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<TranscriptImportResult>> importTranscripts(
            @Valid @RequestBody TranscriptImportRequest request) {
        return ResponseEntity.ok(transcriptImportService.importAll(request));
    }

    @PostMapping("/retention/cleanup")
    @Operation(summary = "보존 기간 초과 영상 데이터 수동 정리",
        description = "발행일이 보존 기간(14일)을 초과한 영상+자막+요약+태깅종목을 즉시 삭제한다. "
            + "정규 스케줄러(매일 새벽 3시)가 이미 실행 중이면 거절된다")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<Integer> cleanupRetention() {
        return ResponseEntity.ok(videoRetentionService.runExclusively()
            .orElseThrow(() -> new ValidationException(VideoFeedErrorCode.RETENTION_JOB_IN_PROGRESS)));
    }
}
