package com.quantlime.expertopinion.controller;

import com.quantlime.expertopinion.dto.response.ExpertOpinionDayResponse;
import com.quantlime.expertopinion.service.ExpertOpinionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "전문가 의견 API")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/expert-opinions")
public class ExpertOpinionController {

    private final ExpertOpinionService expertOpinionService;

    @GetMapping
    @Operation(summary = "하루치 전문가 의견 조회",
        description = "로그인 불필요. date(yyyy-MM-dd)가 없으면 가장 최근 날짜를 돌려준다. "
            + "previousDate·nextDate는 의견이 있는 앞뒤 날짜이며, 저장된 의견이 없으면 date가 null이다. "
            + "의견이 없는 날짜를 지정하면 404")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<ExpertOpinionDayResponse> getDay(@RequestParam(required = false) LocalDate date) {
        return ResponseEntity.ok(expertOpinionService.getDay(date));
    }
}
