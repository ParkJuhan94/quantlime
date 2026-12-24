package com.quantlime.score.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.score.dto.response.ScoreHistoryResponse;
import com.quantlime.score.dto.response.ScoreMapResponse;
import com.quantlime.score.dto.response.ScoreRankingResponse;
import com.quantlime.support.MockedServicesApiTestSupport;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * 공개 체험 모드(subscription.access.open=true)에서는 비로그인도 스코어 랭킹을 본다. 비로그인은 관심 종목이
 * 없으므로 watchlistOnly 기본값(true)이 와도 전 종목 랭킹으로 응답해야 한다(ScoreController 참고).
 */
@Tag("integration")
@TestPropertySource(properties = "subscription.access.open=true")
class ScoreControllerOpenAccessTest extends MockedServicesApiTestSupport {

    private ScoreRankingResponse ranking(String code) {
        return new ScoreRankingResponse(code, "종목" + code, "섹터", null, 1.0, 2.0, 70.0, 10.0, 20.0, 90.0,
            "BUY", null, false, null, false, null, null, null);
    }

    @Test
    @DisplayName("[공개 체험 모드면 비로그인도 200을 받고, watchlistOnly 기본값이어도 전 종목 랭킹을 조회한다]")
    void anonymous_getsAllStocksRanking() throws Exception {
        // given
        given(scoreService.getAllStocksScoreRanking(0, 10, "all", null)).willReturn(List.of(ranking("000001")));

        // when & then
        mockMvc.perform(get("/api/dashboard/scores"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].stockCode").value("000001"));
        verify(scoreService, never()).getDashboardScores(anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("[공개 체험 모드면 비로그인도 점수 이력을 조회한다]")
    void anonymous_getsScoreHistory() throws Exception {
        // given
        given(scoreService.getScoreHistory("005930", 20)).willReturn(new ScoreHistoryResponse("005930", List.of()));

        // when & then
        mockMvc.perform(get("/api/stocks/{code}/score/history", "005930").param("days", "20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.points").isEmpty());
    }

    @Test
    @DisplayName("[공개 체험 모드면 비로그인도 신호 지도 좌표를 조회한다]")
    void anonymous_getsScoreMap() throws Exception {
        // given
        given(scoreMapService.getScoreMap("domestic")).willReturn(new ScoreMapResponse(null, null, List.of()));

        // when & then
        mockMvc.perform(get("/api/dashboard/score-map").param("scope", "domestic"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.quadrants").isEmpty());
    }
}
