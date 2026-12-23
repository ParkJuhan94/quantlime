package com.quantlime.expertopinion.support;

import com.quantlime.expertopinion.domain.Stance;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument.Opinion;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument.Source;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument.Summary;
import java.time.LocalDate;
import java.util.List;

public final class ExpertOpinionFixture {

    private ExpertOpinionFixture() {
    }

    public static ExpertOpinionDocument documentOf(LocalDate date, String headline) {
        return new ExpertOpinionDocument(date,
            List.of(new Summary("겹친 말", "반도체 쏠림")),
            List.of(new Opinion("홍길동", Stance.NEUTRAL, "단기 중립", "12.23 16:00 생방송", headline,
                "근거", "거래대금이 줄었다", List.of("설명 문장"),
                List.of(new Source("삼프로TV", "abcdefghijk", List.of(180, 840))))));
    }
}
