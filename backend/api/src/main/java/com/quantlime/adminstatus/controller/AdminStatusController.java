package com.quantlime.adminstatus.controller;

import com.quantlime.adminstatus.dto.response.CommunityStatusResponse;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse;
import com.quantlime.adminstatus.service.AdminStatusService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 운영 상태 화면이 1분마다 부르는 조회 전용 API. ROLE_ADMIN만 호출 가능(SecurityConfig의 /api/admin/** 매처 참고). */
@Tag(name = "운영 상태 관리자 API")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/status")
public class AdminStatusController {

    private final AdminStatusService adminStatusService;

    @GetMapping("/scores")
    @Operation(summary = "점수·수급 상태",
        description = "국내·해외별 최신 점수 날짜와 기대 날짜, 지연 여부, 시장별 채움 종목 수, 저장된 수급의 최신 거래일을 조회한다. "
            + "지연 기준은 Grafana 알림(quantlime_score_batch_overdue)과 같고 요청할 때마다 새로 계산한다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<ScoreStatusResponse> scores() {
        return ResponseEntity.ok(adminStatusService.getScoreStatus());
    }

    @GetMapping("/contents")
    @Operation(summary = "콘텐츠 처리 상태",
        description = "영상의 자막·요약 대기와 실패 건수, 오늘 텔레그램 다이제스트 생성 현황, Gemini 하루 호출 한도를 조회한다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<ContentStatusResponse> contents() {
        return ResponseEntity.ok(adminStatusService.getContentStatus());
    }

    @GetMapping("/community")
    @Operation(summary = "신고·환불·알림 상태",
        description = "신고로 숨겨진 글과 댓글 수, 토스에 요청한 지 5분이 지나도 결과를 모르는 환불 수, 마지막 점수 랭킹 알림 시각을 조회한다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<CommunityStatusResponse> community() {
        return ResponseEntity.ok(adminStatusService.getCommunityStatus());
    }
}
