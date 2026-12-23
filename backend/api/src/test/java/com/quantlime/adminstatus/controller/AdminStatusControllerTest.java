package com.quantlime.adminstatus.controller;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.adminstatus.dto.response.CommunityStatusResponse;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse.GeminiQuota;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse.TelegramStatusSummary;
import com.quantlime.adminstatus.dto.response.ContentStatusResponse.VideoStatusSummary;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse.GroupStatus;
import com.quantlime.adminstatus.dto.response.ScoreStatusResponse.MarketStatus;
import com.quantlime.adminstatus.service.AdminStatusService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 화면이 읽는 필드 이름과 날짜 모양을 고정한다. 권한(ROLE_ADMIN)은 SecurityConfig의 /api/admin/** 규칙 몫이라 다루지 않는다. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class AdminStatusControllerTest {

    @Mock
    private AdminStatusService adminStatusService;

    @InjectMocks
    private AdminStatusController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setMessageConverters(new JacksonJsonHttpMessageConverter())
            .build();
    }

    @Test
    @DisplayName("[점수 상태의 날짜는 yyyy-MM-dd이고, 모르는 기대일은 null이다]")
    void scores() throws Exception {
        given(adminStatusService.getScoreStatus()).willReturn(new ScoreStatusResponse(
            List.of(new GroupStatus("OVERSEAS", LocalDate.of(2026, 12, 22), null, false, 6118,
                List.of(new MarketStatus("NASDAQ", 98, 100)))),
            LocalDate.of(2026, 12, 23)));

        mockMvc.perform(get("/api/admin/status/scores"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.flowLatestTradeDate").value("2026-12-23"))
            .andExpect(jsonPath("$.groups[0].group").value("OVERSEAS"))
            .andExpect(jsonPath("$.groups[0].latestDate").value("2026-12-22"))
            .andExpect(jsonPath("$.groups[0].expectedDate").isEmpty())
            .andExpect(jsonPath("$.groups[0].overdue").value(false))
            .andExpect(jsonPath("$.groups[0].normalizedStocks").value(6118))
            .andExpect(jsonPath("$.groups[0].markets[0].market").value("NASDAQ"))
            .andExpect(jsonPath("$.groups[0].markets[0].scoredStocks").value(98))
            .andExpect(jsonPath("$.groups[0].markets[0].targetStocks").value(100));
    }

    @Test
    @DisplayName("[콘텐츠 상태는 영상, 텔레그램, Gemini 한도를 나눠 돌려준다]")
    void contents() throws Exception {
        given(adminStatusService.getContentStatus()).willReturn(new ContentStatusResponse(
            new VideoStatusSummary(3, 2, 1, 0, LocalDateTime.of(2026, 12, 23, 12, 0, 5)),
            new TelegramStatusSummary(5, 4, null, null), new GeminiQuota(14, 18)));

        mockMvc.perform(get("/api/admin/status/contents"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.video.waitingTranscript").value(3))
            .andExpect(jsonPath("$.video.overdueTranscript").value(2))
            .andExpect(jsonPath("$.video.lastCollectedAt").value("2026-12-23T12:00:05"))
            .andExpect(jsonPath("$.telegram.digestedChannels").value(4))
            .andExpect(jsonPath("$.telegram.lastDigestAt").isEmpty())
            .andExpect(jsonPath("$.gemini.used").value(14))
            .andExpect(jsonPath("$.gemini.budget").value(18));
    }

    @Test
    @DisplayName("[커뮤니티 상태는 숨긴 글·댓글, 결과 모르는 환불, 마지막 랭킹 알림을 돌려준다]")
    void community() throws Exception {
        given(adminStatusService.getCommunityStatus()).willReturn(
            new CommunityStatusResponse(1, 2, 3, LocalDateTime.of(2026, 12, 23, 8, 30, 1)));

        mockMvc.perform(get("/api/admin/status/community"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.hiddenPosts").value(1))
            .andExpect(jsonPath("$.hiddenComments").value(2))
            .andExpect(jsonPath("$.unresolvedRefunds").value(3))
            .andExpect(jsonPath("$.lastRankingNotifiedAt").value("2026-12-23T08:30:01"));
    }
}
