package com.quantlime.expertopinion.implement;

import com.quantlime.expertopinion.domain.ExpertOpinionDay;
import com.quantlime.expertopinion.repository.ExpertOpinionDayRepository;
import com.quantlime.expertopinion.repository.ExpertOpinionDayRepository.SourceVersion;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ExpertOpinionReader {

    private final ExpertOpinionDayRepository expertOpinionDayRepository;

    public Optional<ExpertOpinionDay> findByDate(LocalDate date) {
        return expertOpinionDayRepository.findByOpinionDate(date);
    }

    public boolean existsByDate(LocalDate date) {
        return expertOpinionDayRepository.existsByOpinionDate(date);
    }

    public Optional<ExpertOpinionDay> findLatest() {
        return expertOpinionDayRepository.findFirstByOrderByOpinionDateDesc();
    }

    public Optional<LocalDate> findPreviousDate(LocalDate date) {
        return expertOpinionDayRepository.findPreviousDate(date);
    }

    public Optional<LocalDate> findNextDate(LocalDate date) {
        return expertOpinionDayRepository.findNextDate(date);
    }

    /** 날짜별로 지금 저장된 내용의 원본 ETag */
    public Map<LocalDate, String> findSourceEtags() {
        return expertOpinionDayRepository.findSourceVersions().stream()
            .collect(Collectors.toMap(SourceVersion::getOpinionDate, SourceVersion::getSourceEtag));
    }
}
