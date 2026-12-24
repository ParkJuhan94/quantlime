package com.quantlime.expertopinion.dto.response;

import com.quantlime.expertopinion.dto.ExpertOpinionDocument;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * @param date         의견 날짜. 저장된 의견이 하나도 없으면 null
 * @param previousDate 의견이 있는 바로 앞 날짜
 * @param nextDate     의견이 있는 바로 뒤 날짜
 */
public record ExpertOpinionDayResponse(
    @Nullable LocalDate date,
    @Nullable LocalDate previousDate,
    @Nullable LocalDate nextDate,
    List<ExpertOpinionDocument.Summary> summaries,
    List<ExpertOpinionDocument.Opinion> opinions
) {

    public static ExpertOpinionDayResponse empty() {
        return new ExpertOpinionDayResponse(null, null, null, List.of(), List.of());
    }
}
