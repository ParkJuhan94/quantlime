package com.quantlime.expertopinion.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.expertopinion.domain.Stance;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument.Opinion;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument.Source;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument.Summary;
import com.quantlime.expertopinion.implement.ExpertOpinionAppender;
import com.quantlime.expertopinion.repository.ExpertOpinionDayRepository;
import com.quantlime.support.MockedServicesApiTestSupport;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@Tag("integration")
class ExpertOpinionControllerTest extends MockedServicesApiTestSupport {

    private static final String URI = "/api/expert-opinions";

    @Autowired
    private ExpertOpinionAppender expertOpinionAppender;

    @Autowired
    private ExpertOpinionDayRepository expertOpinionDayRepository;

    @Test
    @DisplayName("[날짜를 주지 않으면 로그인 없이 가장 최근 의견을 돌려준다]")
    void getDay_withoutDate_returnsLatest() throws Exception {
        // given
        seed(LocalDate.of(2026, 12, 23), "최근 의견");
        seed(LocalDate.of(2026, 12, 19), "지난 의견");

        // when & then
        mockMvc.perform(get(URI))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.date").value("2026-12-23"))
            .andExpect(jsonPath("$.previousDate").value("2026-12-19"))
            .andExpect(jsonPath("$.nextDate").isEmpty())
            .andExpect(jsonPath("$.summaries[0].label").value("겹친 말"))
            .andExpect(jsonPath("$.opinions[0].headline").value("최근 의견"))
            .andExpect(jsonPath("$.opinions[0].stance").value("NEUTRAL"))
            .andExpect(jsonPath("$.opinions[0].sources[0].videoId").value("abcdefghijk"))
            .andExpect(jsonPath("$.opinions[0].sources[0].seconds[1]").value(840));
    }

    @Test
    @DisplayName("[날짜를 주면 그날 의견과, 의견이 있는 앞뒤 날짜를 돌려준다]")
    void getDay_withDate_returnsNeighbors() throws Exception {
        // given
        seed(LocalDate.of(2026, 12, 18), "앞");
        seed(LocalDate.of(2026, 12, 21), "가운데");
        seed(LocalDate.of(2026, 12, 23), "뒤");

        // when & then
        mockMvc.perform(get(URI).param("date", "2026-12-21"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.opinions[0].headline").value("가운데"))
            .andExpect(jsonPath("$.previousDate").value("2026-12-18"))
            .andExpect(jsonPath("$.nextDate").value("2026-12-23"));
    }

    @Test
    @DisplayName("[의견이 없는 날짜는 404를 돌려준다]")
    void getDay_missingDate_returns404() throws Exception {
        mockMvc.perform(get(URI).param("date", "2026-12-20"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("EO_000"));
    }

    @Test
    @DisplayName("[저장된 의견이 하나도 없으면 빈 응답을 돌려준다]")
    void getDay_nothingStored_returnsEmpty() throws Exception {
        mockMvc.perform(get(URI))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.date").isEmpty())
            .andExpect(jsonPath("$.opinions").isEmpty());
    }

    @Test
    @DisplayName("[같은 날짜를 다시 저장하면 행을 늘리지 않고 내용을 바꾼다]")
    void upsert_sameDate_replaces() throws Exception {
        // given
        LocalDate date = LocalDate.of(2026, 12, 23);
        seed(date, "고치기 전");

        // when
        expertOpinionAppender.upsert(documentOf(date, "고친 뒤"), "etag-2");

        // then
        assertThat(expertOpinionDayRepository.findAll()).singleElement()
            .satisfies(day -> assertThat(day.getSourceEtag()).isEqualTo("etag-2"));
        mockMvc.perform(get(URI)).andExpect(jsonPath("$.opinions[0].headline").value("고친 뒤"));
    }

    private void seed(LocalDate date, String headline) {
        expertOpinionAppender.upsert(documentOf(date, headline), "etag-1");
    }

    private static ExpertOpinionDocument documentOf(LocalDate date, String headline) {
        return new ExpertOpinionDocument(date,
            List.of(new Summary("겹친 말", "반도체 쏠림")),
            List.of(new Opinion("홍길동", Stance.NEUTRAL, "단기 중립", "12.23 16:00 생방송", headline,
                "근거", "거래대금이 줄었다", List.of("설명 문장"),
                List.of(new Source("삼프로TV", "abcdefghijk", List.of(180, 840))))));
    }
}
