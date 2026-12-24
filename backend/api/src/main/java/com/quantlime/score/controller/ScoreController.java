package com.quantlime.score.controller;

import com.quantlime.auth.resolver.LoginUser;
import com.quantlime.auth.resolver.OptionalLoginUser;
import com.quantlime.common.exception.ForbiddenException;
import com.quantlime.market.domain.RankingPeriod;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.dto.response.ScoreHistoryResponse;
import com.quantlime.score.dto.response.ScoreMapResponse;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import com.quantlime.score.dto.response.ScoreResponse;
import com.quantlime.score.dto.response.WatchlistStateResponse;
import com.quantlime.score.service.ScoreMapService;
import com.quantlime.score.service.ScoreService;
import com.quantlime.subscription.exception.SubscriptionErrorCode;
import com.quantlime.subscription.service.SubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@Tag(name = "스코어 API")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class ScoreController {

    private final ScoreService scoreService;
    private final ScoreMapService scoreMapService;
    private final SubscriptionService subscriptionService;

    @GetMapping("/stocks/{stockCode}/score")
    @Operation(
        summary = "종목 스코어 조회(구독자 전용)",
        description = "가장 최근에 계산된 종목의 추세추종/평균회귀 스코어와 등급을 조회한다. "
            + "구독중(status=ACTIVE)이 아니면 403(SUB_006)."
    )
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<ScoreResponse> getScore(
        @PathVariable String stockCode, @OptionalLoginUser Long userId) {
        requirePremium(userId);
        return ResponseEntity.ok(scoreService.getScore(stockCode));
    }

    @GetMapping("/stocks/{stockCode}/score/history")
    @Operation(
        summary = "종목 스코어 이력 조회(구독자 전용)",
        description = "최근 days 거래일의 추세추종/평균회귀 스코어와 사분면을 산출일 오름차순으로 조회한다. "
            + "이력이 없으면 points가 빈 배열이고, 시세는 포함하지 않는다. 구독중(status=ACTIVE)이 아니면 403(SUB_006)."
    )
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<ScoreHistoryResponse> getScoreHistory(
        @PathVariable String stockCode,
        @RequestParam(defaultValue = "60")
        @Min(value = 1, message = "days는 1 이상이어야 합니다.")
        @Max(value = 120, message = "days는 120 이하여야 합니다.") int days,
        @OptionalLoginUser Long userId) {
        requirePremium(userId);
        return ResponseEntity.ok(scoreService.getScoreHistory(stockCode, days));
    }

    @GetMapping("/dashboard/scores")
    @Operation(
        summary = "스코어 랭킹 조회(구독자 전용)",
        description = "watchlistOnly=true(기본값)면 로그인 사용자의 관심 종목만, false면 전 상장종목 상위 N개를 "
            + "종합점수 내림차순으로 조회한다. scope=domestic|overseas로 시장을 좁힐 수 있고, 기본값 all은 국내/해외를 "
            + "구분 없이 섞어 정렬한다. period=1w|1mo|3mo|6mo|1y면 기간 시작 대비 종합점수 변화량 내림차순으로 정렬한다"
            + "(realtime/1d는 기존과 동일). quadrant를 주면 대상 종목 중 그 사분면에 있는 종목만으로 순위를 매긴다. "
            + "page는 순위를 50개씩 나눈 묶음 번호(0부터)이고 limit은 그 묶음에서 앞의 몇 개를 줄지다. 구독중(status=ACTIVE)이 아니면 403(SUB_006). "
            + "평균 거래대금(avgTradingValue)은 ADMIN에게만 내려주고 그 외에는 null."
    )
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<ScoreRankingResponse>> getDashboardScores(
        @RequestParam(defaultValue = "true") boolean watchlistOnly,
        @RequestParam(defaultValue = "10")
        @Min(value = 1, message = "limit는 1 이상이어야 합니다.")
        @Max(value = 50, message = "limit는 50 이하여야 합니다.") int limit,
        @RequestParam(defaultValue = "0")
        @Min(value = 0, message = "page는 0 이상이어야 합니다.")
        @Max(value = 200, message = "page는 200 이하여야 합니다.") int page,
        @RequestParam(defaultValue = "all")
        @Pattern(regexp = "all|domestic|overseas", message = "scope는 all, domestic, overseas 중 하나여야 합니다.") String scope,
        @RequestParam(defaultValue = "realtime")
        @Pattern(regexp = "realtime|1d|1w|1mo|3mo|6mo|1y",
            message = "period는 realtime, 1d, 1w, 1mo, 3mo, 6mo, 1y 중 하나여야 합니다.") String period,
        @RequestParam(required = false)
        @Pattern(regexp = "trend_up_oversold|trend_up_overbought|trend_down_oversold|trend_down_overbought",
            message = "quadrant는 trend_up_oversold, trend_up_overbought, trend_down_oversold, "
                + "trend_down_overbought 중 하나여야 합니다.") @Nullable String quadrant,
        @OptionalLoginUser Long userId,
        HttpServletRequest request) {
        requirePremium(userId);
        List<ScoreRankingResponse> ranking = findRanking(
            userId, watchlistOnly, page, limit, scope, period, quadrant == null ? null : Quadrant.of(quadrant));
        return ResponseEntity.ok(request.isUserInRole("ADMIN")
            ? ranking
            : ranking.stream().map(ScoreRankingResponse::withoutMarketData).toList());
    }

    @GetMapping("/dashboard/score-map")
    @Operation(
        summary = "신호 지도 좌표 조회(구독자 전용)",
        description = "랭킹 대상 전 종목의 두 점수를 사분면별로 묶어 준다. points의 각 원소는 객체가 아니라 "
            + "[종목코드, 종목명, 추세추종, 평균회귀] 배열이고 점수는 소수 첫째 자리까지다. change는 직전 산출일 대비 종목 수 "
            + "변화이며, 비교할 수 없으면 previousScoreDate와 함께 null. 시세는 포함하지 않는다. "
            + "구독중(status=ACTIVE)이 아니면 403(SUB_006)."
    )
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<ScoreMapResponse> getScoreMap(
        @RequestParam
        @Pattern(regexp = "domestic|overseas", message = "scope는 domestic, overseas 중 하나여야 합니다.") String scope,
        @OptionalLoginUser Long userId) {
        requirePremium(userId);
        return ResponseEntity.ok(scoreMapService.getScoreMap(scope));
    }

    @GetMapping("/dashboard/watchlist-states")
    @Operation(
        summary = "관심종목 사분면 상태 조회(로그인 + 구독자 전용)",
        description = "관심종목마다 최신 스코어의 사분면(quadrant)과 직전 산출일의 사분면(previousQuadrant)을 관심종목 "
            + "순서대로 돌려준다. 스코어가 없는 종목은 점수·사분면이 null. scope=domestic|overseas로 시장을 좁힌다. "
            + "비로그인은 401, 구독중(status=ACTIVE)이 아니면 403(SUB_006)."
    )
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<WatchlistStateResponse>> getWatchlistStates(
        @RequestParam(defaultValue = "all")
        @Pattern(regexp = "all|domestic|overseas", message = "scope는 all, domestic, overseas 중 하나여야 합니다.") String scope,
        @LoginUser Long userId) {
        requirePremium(userId);
        return ResponseEntity.ok(scoreService.getWatchlistStates(userId, scope));
    }

    private List<ScoreRankingResponse> findRanking(
        Long userId, boolean watchlistOnly, int page, int limit, String scope, String period,
        @Nullable Quadrant quadrant) {
        // 공개 체험 모드(subscription.access.open)에선 비로그인(userId == null)도 여기 도달한다 -
        // 관심 종목이 없으니 watchlistOnly를 무시하고 전 종목 랭킹을 준다. 잠금 모드에선
        // requirePremium 통과가 곧 로그인이라 이 분기의 결과가 바뀌지 않는다.
        boolean effectiveWatchlistOnly = watchlistOnly && userId != null;
        RankingPeriod rankingPeriod = RankingPeriod.of(period);
        if (!rankingPeriod.isIntraday()) {
            return scoreService.getScoreChangeRanking(
                userId, effectiveWatchlistOnly, page, limit, scope, rankingPeriod, quadrant);
        }
        if (effectiveWatchlistOnly) {
            // 관심 종목은 첫 묶음에 전부 내려준다.
            return page == 0 ? scoreService.getDashboardScores(userId, scope, quadrant) : List.of();
        }
        return scoreService.getAllStocksScoreRanking(page, limit, scope, quadrant);
    }

    private void requirePremium(Long userId) {
        if (!subscriptionService.hasPremiumAccess(userId)) {
            throw new ForbiddenException(SubscriptionErrorCode.PREMIUM_REQUIRED);
        }
    }
}
