package com.quantlime.flowscore.controller;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.auth.jwt.JwtTokenProvider;
import com.quantlime.flowscore.dto.response.StockFlowScoreResponse;
import com.quantlime.subscription.SubscriptionFixture;
import com.quantlime.subscription.SubscriptionPlanFixture;
import com.quantlime.subscription.domain.SubscriptionPlan;
import com.quantlime.subscription.repository.SubscriptionPlanRepository;
import com.quantlime.subscription.repository.SubscriptionRepository;
import com.quantlime.support.MockedServicesApiTestSupport;
import com.quantlime.user.UserFixture;
import com.quantlime.user.domain.OAuthProvider;
import com.quantlime.user.domain.User;
import com.quantlime.user.repository.UserRepository;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** 수급 점수 조회는 구독자 전용이다 - 경로는 permitAll이고 컨트롤러가 {@code hasPremiumAccess}로 403(SUB_006)을 판정한다. */
@Tag("integration")
class FlowScoreControllerTest extends MockedServicesApiTestSupport {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    private String subscriberAuth;
    private String freeAuth;

    @BeforeEach
    void setUp() {
        User subscriber = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "sub"));
        User freeUser = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "free"));
        SubscriptionPlan plan = subscriptionPlanRepository.save(SubscriptionPlanFixture.createPlan());
        subscriptionRepository.save(SubscriptionFixture.createSubscription(subscriber, plan));
        subscriberAuth = "Bearer " + jwtTokenProvider.createAccessToken(subscriber.getId(), subscriber.getRole());
        freeAuth = "Bearer " + jwtTokenProvider.createAccessToken(freeUser.getId(), freeUser.getRole());
    }

    @Test
    @DisplayName("[비로그인/비구독자는 403(SUB_006)이고 서비스는 호출되지 않는다]")
    void nonSubscriber_isForbidden() throws Exception {
        mockMvc.perform(get("/api/stocks/{code}/flow-score", "005930"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SUB_006"));
        mockMvc.perform(get("/api/stocks/{code}/flow-score", "005930").header("Authorization", freeAuth))
            .andExpect(status().isForbidden());

        org.mockito.Mockito.verifyNoInteractions(flowScoreService);
    }

    @Test
    @DisplayName("[구독자는 최신 수급 점수 5개를 받고 결측 후보는 null이다]")
    void subscriber_getsLatestFlowScore() throws Exception {
        given(flowScoreService.getLatest("005930")).willReturn(Optional.of(
            new StockFlowScoreResponse(LocalDate.of(2026, 12, 5), 61.5, 55.0, 70.0, null, null)));

        mockMvc.perform(get("/api/stocks/{code}/flow-score", "005930").header("Authorization", subscriberAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tradeDate").value("2026-12-05"))
            .andExpect(jsonPath("$.smartMoney").value(61.5))
            .andExpect(jsonPath("$.foreign").value(55.0))
            .andExpect(jsonPath("$.institution").value(70.0))
            .andExpect(jsonPath("$.pensionFund").doesNotExist())
            .andExpect(jsonPath("$.investmentTrust").doesNotExist());
    }

    @Test
    @DisplayName("[해외 종목이거나 계산된 값이 없으면 204다]")
    void subscriber_noScore_isNoContent() throws Exception {
        given(flowScoreService.getLatest("AAPL")).willReturn(Optional.empty());

        mockMvc.perform(get("/api/stocks/{code}/flow-score", "AAPL").header("Authorization", subscriberAuth))
            .andExpect(status().isNoContent());
    }
}
