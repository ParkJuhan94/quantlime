package com.quantlime.expertopinion.service;

import com.quantlime.common.exception.NotFoundException;
import com.quantlime.expertopinion.domain.ExpertOpinionDay;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument;
import com.quantlime.expertopinion.dto.response.ExpertOpinionDayResponse;
import com.quantlime.expertopinion.exception.ExpertOpinionErrorCode;
import com.quantlime.expertopinion.implement.ExpertOpinionReader;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class ExpertOpinionService {

    private final ExpertOpinionReader expertOpinionReader;
    private final ObjectMapper objectMapper;

    /** {@code date}가 없으면 가장 최근 날짜를 돌려준다. */
    @Transactional(readOnly = true)
    public ExpertOpinionDayResponse getDay(@Nullable LocalDate date) {
        if (date == null) {
            return expertOpinionReader.findLatest().map(this::toResponse).orElseGet(ExpertOpinionDayResponse::empty);
        }
        return expertOpinionReader.findByDate(date).map(this::toResponse)
            .orElseThrow(() -> new NotFoundException(ExpertOpinionErrorCode.NOT_FOUND_EXPERT_OPINION));
    }

    private ExpertOpinionDayResponse toResponse(ExpertOpinionDay day) {
        ExpertOpinionDocument document = objectMapper.readValue(day.getPayload(), ExpertOpinionDocument.class);
        LocalDate date = day.getOpinionDate();
        return new ExpertOpinionDayResponse(date,
            expertOpinionReader.findPreviousDate(date).orElse(null),
            expertOpinionReader.findNextDate(date).orElse(null),
            document.summaries(), document.opinions());
    }
}
