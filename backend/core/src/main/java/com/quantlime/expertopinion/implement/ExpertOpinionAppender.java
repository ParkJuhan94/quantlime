package com.quantlime.expertopinion.implement;

import com.quantlime.expertopinion.domain.ExpertOpinionDay;
import com.quantlime.expertopinion.dto.ExpertOpinionDocument;
import com.quantlime.expertopinion.repository.ExpertOpinionDayRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class ExpertOpinionAppender {

    private final ExpertOpinionDayRepository expertOpinionDayRepository;
    private final ObjectMapper objectMapper;

    /** 같은 날짜가 이미 있으면 내용을 바꾼다 - 올린 뒤에 고친 의견도 반영되게 한다. */
    @Transactional
    public void upsert(ExpertOpinionDocument document, String sourceEtag) {
        String payload = objectMapper.writeValueAsString(document);
        expertOpinionDayRepository.findByOpinionDate(document.date()).ifPresentOrElse(
            day -> day.replace(payload, sourceEtag),
            () -> expertOpinionDayRepository.save(ExpertOpinionDay.of(document.date(), payload, sourceEtag)));
    }
}
