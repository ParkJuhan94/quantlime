package com.quantlime.flowscore.controller;

import com.quantlime.auth.resolver.OptionalLoginUser;
import com.quantlime.common.exception.ForbiddenException;
import com.quantlime.flowscore.dto.response.StockFlowScoreResponse;
import com.quantlime.flowscore.service.FlowScoreService;
import com.quantlime.subscription.exception.SubscriptionErrorCode;
import com.quantlime.subscription.service.SubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "수급 점수 API")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/stocks/{stockCode}")
public class FlowScoreController {

    private final FlowScoreService flowScoreService;
    private final SubscriptionService subscriptionService;

    @GetMapping("/flow-score")
    @Operation(
        summary = "종목 수급 점수 조회(구독자 전용)",
        description = "국내 종목의 가장 최근 수급 점수(0~100)를 조회한다 - 외국인·기관 순매수의 강도와 지속성을 합친 표시 지표이며 "
            + "smartMoney(외국인+기관)·foreign·institution·pensionFund·investmentTrust 5개다. 계산 윈도우에 결측이 있으면 "
            + "해당 값은 null. 검증에서 값이 높았던 종목이 이후 시장 대비 덜 오른 경향이 있어 매수 신호가 아니다(종합점수·등급·랭킹에 "
            + "반영하지 않는다). 해외 종목이거나 아직 계산된 값이 없으면 204. 구독 접근 판정(공개 체험 모드 포함)을 통과하지 "
            + "못하면 403(SUB_006)."
    )
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<StockFlowScoreResponse> getFlowScore(
        @PathVariable String stockCode, @OptionalLoginUser Long userId) {
        if (!subscriptionService.hasPremiumAccess(userId)) {
            throw new ForbiddenException(SubscriptionErrorCode.PREMIUM_REQUIRED);
        }
        return flowScoreService.getLatest(stockCode)
            .map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
