package com.quantlime.flowscore.controller;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.flowscore.dto.response.StockFlowScoreResponse;
import com.quantlime.support.MockedServicesApiTestSupport;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * 공개 체험 모드(subscription.access.open=true, 운영 설정)에서는 비로그인도 수급 점수를 본다 - 게이트가 실제 구독이 아니라
 * {@code hasPremiumAccess}를 쓰는지 고정한다(ScoreControllerOpenAccessTest와 같은 컨텍스트를 공유한다).
 */
@Tag("integration")
@TestPropertySource(properties = "subscription.access.open=true")
class FlowScoreControllerOpenAccessTest extends MockedServicesApiTestSupport {

    @Test
    @DisplayName("[공개 체험 모드면 비로그인도 200으로 수급 점수를 받는다]")
    void anonymous_getsFlowScore() throws Exception {
        given(flowScoreService.getLatest("005930")).willReturn(Optional.of(
            new StockFlowScoreResponse(LocalDate.of(2026, 12, 5), 61.5, null, null, null, null)));

        mockMvc.perform(get("/api/stocks/{code}/flow-score", "005930"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.smartMoney").value(61.5));
    }
}
