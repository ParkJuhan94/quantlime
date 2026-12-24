package com.quantlime.score.controller;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.auth.jwt.JwtTokenProvider;
import com.quantlime.market.domain.RankingPeriod;
import com.quantlime.score.domain.Quadrant;
import com.quantlime.score.dto.response.ScoreHistoryResponse;
import com.quantlime.score.dto.response.ScoreHistoryResponse.ScorePointResponse;
import com.quantlime.score.dto.response.ScoreMapResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.PointResponse;
import com.quantlime.score.dto.response.ScoreMapResponse.QuadrantStocksResponse;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import com.quantlime.score.dto.response.WatchlistStateResponse;
import com.quantlime.subscription.SubscriptionFixture;
import com.quantlime.subscription.SubscriptionPlanFixture;
import com.quantlime.subscription.domain.SubscriptionPlan;
import com.quantlime.subscription.repository.SubscriptionPlanRepository;
import com.quantlime.subscription.repository.SubscriptionRepository;
import com.quantlime.support.MockedServicesApiTestSupport;
import com.quantlime.user.UserFixture;
import com.quantlime.user.domain.OAuthProvider;
import com.quantlime.user.domain.User;
import com.quantlime.user.domain.UserRole;
import com.quantlime.user.repository.UserRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.json.JsonCompareMode;

/**
 * 스코어/백테스트는 구독자 전용이다(CLAUDE.md §6) - 경로 자체는 permitAll이고 컨트롤러가
 * Subscription.status=ACTIVE로 403(SUB_006)을 판정하므로, 게이팅 규칙이 이 테스트의 핵심이다.
 * 스코어 계산/조회 자체는 ScoreServiceTest 몫이라 ScoreService는 목으로 격리한다.
 */
@Tag("integration")
class ScoreControllerTest extends MockedServicesApiTestSupport {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    private User subscriber;
    private User freeUser;
    private String subscriberAuth;
    private String freeAuth;

    @BeforeEach
    void setUp() {
        subscriber = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "sub"));
        freeUser = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "free"));
        SubscriptionPlan plan = subscriptionPlanRepository.save(SubscriptionPlanFixture.createPlan());
        subscriptionRepository.save(SubscriptionFixture.createSubscription(subscriber, plan));
        subscriberAuth = "Bearer " + jwtTokenProvider.createAccessToken(subscriber.getId(), subscriber.getRole());
        freeAuth = "Bearer " + jwtTokenProvider.createAccessToken(freeUser.getId(), freeUser.getRole());
    }

    private ScoreRankingResponse ranking(String code) {
        return new ScoreRankingResponse(code, "종목" + code, "섹터", null, 1.0, 2.0, 70.0, 10.0, 20.0, 90.0,
            "BUY", null, false, null, false, null, null, null);
    }

    @Test
    @DisplayName("[비로그인/비구독자는 403(SUB_006), 스코어 서비스는 호출되지 않는다]")
    void nonSubscriber_isForbidden() throws Exception {
        mockMvc.perform(get("/api/dashboard/scores")).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SUB_006"));
        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", freeAuth))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/stocks/{code}/score", "005930").header("Authorization", freeAuth))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/stocks/{code}/score/history", "005930"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SUB_006"));

        mockMvc.perform(get("/api/dashboard/score-map").param("scope", "domestic"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SUB_006"));

        org.mockito.Mockito.verifyNoInteractions(scoreService, scoreMapService);
    }

    @Test
    @DisplayName("[신호 지도는 종목을 [코드, 이름, 추세추종, 평균회귀] 배열로 내려준다]")
    void subscriber_scoreMap() throws Exception {
        // given
        given(scoreMapService.getScoreMap("domestic")).willReturn(new ScoreMapResponse(
            LocalDate.of(2026, 11, 27), LocalDate.of(2026, 11, 26),
            List.of(new QuadrantStocksResponse("상승추세 눌림목", 1, -3,
                List.of(new PointResponse("005380", "현대차", 68.1, 53.6))))));

        // when & then
        mockMvc.perform(get("/api/dashboard/score-map").header("Authorization", subscriberAuth)
                .param("scope", "domestic"))
            .andExpect(status().isOk())
            .andExpect(content().json("""
                {"scoreDate":"2026-11-27","previousScoreDate":"2026-11-26","quadrants":[
                  {"quadrant":"상승추세 눌림목","count":1,"change":-3,"points":[["005380","현대차",68.1,53.6]]}]}
                """, JsonCompareMode.STRICT));
    }

    @Test
    @DisplayName("[신호 지도의 scope는 필수이고 domestic·overseas만 허용한다(400)]")
    void scoreMap_invalidScope_returns400() throws Exception {
        mockMvc.perform(get("/api/dashboard/score-map").header("Authorization", subscriberAuth))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/dashboard/score-map").header("Authorization", subscriberAuth).param("scope", "all"))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("[구독자가 watchlistOnly=false로 호출하면 전체 랭킹(limit/scope 전달)을 받는다]")
    void subscriber_allRanking() throws Exception {
        given(scoreService.getAllStocksScoreRanking(0, 20, "domestic", null)).willReturn(List.of(ranking("000001")));

        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth)
                .param("watchlistOnly", "false").param("limit", "20").param("scope", "domestic"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].stockCode").value("000001"));
    }

    @Test
    @DisplayName("[quadrant를 주면 그 사분면으로 거른 전체 랭킹을 요청한다]")
    void subscriber_allRankingWithQuadrant() throws Exception {
        given(scoreService.getAllStocksScoreRanking(0, 50, "overseas", Quadrant.TREND_DOWN_OVERBOUGHT))
            .willReturn(List.of(ranking("AAPL")));

        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth)
                .param("watchlistOnly", "false").param("limit", "50").param("scope", "overseas")
                .param("quadrant", "trend_down_overbought"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].stockCode").value("AAPL"));
    }

    @Test
    @DisplayName("[page를 주면 그 묶음을 요청하고, 관심종목은 첫 묶음에 전부 주므로 다음 묶음이 비어 있다]")
    void subscriber_page() throws Exception {
        given(scoreService.getAllStocksScoreRanking(1, 50, "domestic", null)).willReturn(List.of(ranking("000051")));

        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth)
                .param("watchlistOnly", "false").param("limit", "50").param("page", "1").param("scope", "domestic"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].stockCode").value("000051"));
        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth).param("page", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    @DisplayName("[watchlistOnly 기본값(true)이면 내 관심종목 스코어를 조회한다]")
    void subscriber_watchlistDefault() throws Exception {
        given(scoreService.getDashboardScores(subscriber.getId(), "all", null)).willReturn(List.of(ranking("000002")));

        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].stockCode").value("000002"));
        verify(scoreService).getDashboardScores(subscriber.getId(), "all", null);
    }

    @Test
    @DisplayName("[limit는 1~50, page는 0~200, scope·quadrant는 정해진 값만 허용한다(400)]")
    void invalidParams_return400() throws Exception {
        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth).param("limit", "0"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth).param("limit", "51"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth).param("page", "-1"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth).param("page", "201"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth).param("scope", "asia"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/dashboard/scores").header("Authorization", subscriberAuth).param("quadrant", "up"))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("[점수 이력은 기본 60거래일을 요청하고 날짜·두 점수·사분면만 내려준다]")
    void scoreHistory_defaultDays() throws Exception {
        // given
        given(scoreService.getScoreHistory("005930", 60)).willReturn(new ScoreHistoryResponse("005930",
            List.of(new ScorePointResponse(LocalDate.of(2026, 12, 21), 63.5, 49.5, "추세 연장·과열"))));

        // when & then
        mockMvc.perform(get("/api/stocks/{code}/score/history", "005930").header("Authorization", subscriberAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stockCode").value("005930"))
            .andExpect(jsonPath("$.points[0].scoreDate").value("2026-12-21"))
            .andExpect(jsonPath("$.points[0].trendScore").value(63.5))
            .andExpect(jsonPath("$.points[0].meanReversionScore").value(49.5))
            .andExpect(jsonPath("$.points[0].quadrant").value("추세 연장·과열"))
            .andExpect(jsonPath("$.points[0].length()").value(4));
    }

    @Test
    @DisplayName("[점수 이력의 days는 1~120만 허용한다(400)]")
    void scoreHistory_invalidDays_return400() throws Exception {
        for (String days : List.of("0", "121")) {
            mockMvc.perform(get("/api/stocks/{code}/score/history", "005930")
                    .header("Authorization", subscriberAuth).param("days", days))
                .andExpect(status().isBadRequest());
        }
    }

    @Test
    @DisplayName("[관심종목 상태는 로그인한 구독자에게만 준다(비로그인 401, 비구독 403)]")
    void watchlistStates_requiresLoginAndSubscription() throws Exception {
        // given
        given(scoreService.getWatchlistStates(subscriber.getId(), "domestic"))
            .willReturn(List.of(new WatchlistStateResponse("005930", "삼성전자", 63.5, 49.5,
                "추세 연장·과열", "낙폭과대·위험")));

        // when & then
        mockMvc.perform(get("/api/dashboard/watchlist-states")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/dashboard/watchlist-states").header("Authorization", freeAuth))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SUB_006"));
        mockMvc.perform(get("/api/dashboard/watchlist-states").header("Authorization", subscriberAuth)
                .param("scope", "domestic"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].previousQuadrant").value("낙폭과대·위험"));
    }

    @Test
    @DisplayName("[평균 거래대금은 시세라서 ADMIN에게만 내려주고 일반 구독자에게는 비운다]")
    void avgTradingValue_onlyForAdmin() throws Exception {
        // given
        ScoreRankingResponse withTradingValue = new ScoreRankingResponse("000001", "종목", "섹터", null, 1.0, 2.0, 70.0,
            10.0, 20.0, 90.0, "BUY", null, false, null, false, 5_000_000_000.0, 3.5, 15);
        given(scoreService.getAllStocksScoreRanking(0, 10, "all", null)).willReturn(List.of(withTradingValue));
        given(scoreService.getDashboardScores(subscriber.getId(), "all", null)).willReturn(List.of(withTradingValue));
        given(scoreService.getScoreChangeRanking(subscriber.getId(), false, 0, 10, "all", RankingPeriod.of("1w"), null))
            .willReturn(List.of(withTradingValue));
        String adminAuth = "Bearer " + jwtTokenProvider.createAccessToken(subscriber.getId(), UserRole.ADMIN);

        // when & then: 전 종목·관심종목·기간 변화량 세 경로 모두 점수는 남고 거래대금만 빈다
        for (String query : List.of("?watchlistOnly=false", "", "?watchlistOnly=false&period=1w")) {
            mockMvc.perform(get("/api/dashboard/scores" + query).header("Authorization", subscriberAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].compositeScore").value(70.0))
                .andExpect(jsonPath("$[0].scoreChange").value(3.5))
                .andExpect(jsonPath("$[0].shortHistoryDays").value(15))
                .andExpect(jsonPath("$[0].avgTradingValue").isEmpty());
        }
        mockMvc.perform(get("/api/dashboard/scores?watchlistOnly=false").header("Authorization", adminAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].avgTradingValue").value(5_000_000_000.0));
    }
}
